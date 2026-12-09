package com.medalert.ai;

import com.medalert.db.DatabaseManager;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import weka.classifiers.Classifier;
import weka.classifiers.Evaluation;
import weka.classifiers.trees.J48;
import weka.core.Attribute;
import weka.core.DenseInstance;
import weka.core.Instance;
import weka.core.Instances;
import weka.core.SerializationHelper;
import weka.core.converters.ArffSaver;

/**
 * Genuine Local Edge AI Engine using Weka J48 Decision Tree.
 * Runs 100% locally on the laptop with zero Python or cloud AI APIs.
 *
 * Disclaimer: Models trained on synthetic bootstrap data are for educational
 * demonstration only and are NOT clinically validated.
 */
public class EdgeAIEngine {
    private static final String MODEL_VERSION = "weka-j48-v1.0";
    private static final Path MODEL_PATH = Path.of("edge-ai", "medalert_risk.model");
    private static final Path ARFF_PATH = Path.of("edge-ai", "training_data.arff");
    private static final int MIN_REAL_RECORDS = 5;

    private final DatabaseManager db;
    private Classifier classifier;
    private Instances datasetHeader;
    private boolean syntheticTrained = false;
    private double lastAccuracy = 0.0;
    private double lastPrecision = 0.0;
    private double lastRecall = 0.0;
    private int trainingSampleCount = 0;

    public EdgeAIEngine(DatabaseManager db) {
        this.db = db;
        this.datasetHeader = buildHeader();
        loadSavedModelIfPresent();
    }

    private Instances buildHeader() {
        ArrayList<Attribute> attrs = new ArrayList<>();
        attrs.add(new Attribute("hour_of_day"));
        attrs.add(new Attribute("day_of_week"));
        attrs.add(new Attribute("prior_missed_count"));
        attrs.add(new Attribute("avg_delay_seconds"));
        attrs.add(new Attribute("recent_adherence_rate"));
        attrs.add(new Attribute("prior_reminder_freq"));
        List<String> classes = List.of("LOW", "MEDIUM", "HIGH");
        attrs.add(new Attribute("missed_risk", classes));

        Instances header = new Instances("MedAlertAdherence", attrs, 0);
        header.setClassIndex(attrs.size() - 1);
        return header;
    }

    private void loadSavedModelIfPresent() {
        try {
            if (Files.exists(MODEL_PATH)) {
                Object obj = SerializationHelper.read(MODEL_PATH.toString());
                if (obj instanceof Classifier c) {
                    this.classifier = c;
                    this.syntheticTrained = true; // Saved bootstrap or local model
                }
            }
        } catch (Exception ignored) {
            this.classifier = null;
        }
    }

    public synchronized Map<String, Object> trainModel(boolean allowSyntheticBootstrap) {
        List<Map<String, Object>> history = db.getMedicineHistory();
        Instances data = new Instances(datasetHeader);

        if (history.size() >= MIN_REAL_RECORDS) {
            syntheticTrained = false;
            int missedSoFar = 0;
            double totalDelay = 0;
            int delayCount = 0;
            for (int i = 0; i < history.size(); i++) {
                Map<String, Object> row = history.get(i);
                boolean missed = "MISSED".equals(String.valueOf(row.get("takenStatus")));
                Object delayObj = row.get("responseDelaySeconds");
                double delay = delayObj instanceof Number n ? n.doubleValue() : (missed ? 900.0 : 60.0);
                if (missed) missedSoFar++;
                else {
                    totalDelay += delay;
                    delayCount++;
                }
                double adherence = (i + 1 - missedSoFar) / (double) (i + 1);
                String risk = missed ? "HIGH" : (delay > 300 ? "MEDIUM" : "LOW");

                LocalDateTime dt = LocalDateTime.now();
                try {
                    String ts = String.valueOf(row.get("triggerTime")).replace(" ", "T");
                    if (ts.length() >= 16) dt = LocalDateTime.parse(ts.substring(0, 16));
                } catch (Exception ignored) {}

                data.add(makeInstance(
                        dt.getHour(),
                        dt.getDayOfWeek().getValue(),
                        missedSoFar,
                        delayCount > 0 ? totalDelay / delayCount : 120.0,
                        adherence,
                        i + 1,
                        risk,
                        data));
            }
        } else if (allowSyntheticBootstrap) {
            syntheticTrained = true;
            generateSyntheticData(data, 120);
        } else {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("status", "INSUFFICIENT_DATA");
            res.put("realRecords", history.size());
            res.put("requiredRecords", MIN_REAL_RECORDS);
            res.put("message", "Need at least " + MIN_REAL_RECORDS + " real reminder history records, or enable synthetic demo training.");
            return res;
        }

        try {
            J48 tree = new J48();
            tree.setConfidenceFactor(0.25f);
            tree.setMinNumObj(2);
            tree.buildClassifier(data);
            this.classifier = tree;
            this.trainingSampleCount = data.numInstances();

            Evaluation eval = new Evaluation(data);
            int folds = Math.min(10, Math.max(2, data.numInstances()));
            eval.crossValidateModel(tree, data, folds, new Random(42));
            this.lastAccuracy = eval.pctCorrect();
            this.lastPrecision = eval.weightedPrecision() * 100.0;
            this.lastRecall = eval.weightedRecall() * 100.0;

            Files.createDirectories(MODEL_PATH.getParent());
            SerializationHelper.write(MODEL_PATH.toString(), tree);
            ArffSaver saver = new ArffSaver();
            saver.setInstances(data);
            saver.setFile(new File(ARFF_PATH.toString()));
            saver.writeBatch();

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("status", "TRAINED");
            res.put("modelVersion", MODEL_VERSION);
            res.put("isSyntheticTraining", syntheticTrained);
            res.put("samples", trainingSampleCount);
            res.put("accuracyPct", Math.round(lastAccuracy * 100.0) / 100.0);
            res.put("precisionPct", Math.round(lastPrecision * 100.0) / 100.0);
            res.put("recallPct", Math.round(lastRecall * 100.0) / 100.0);
            res.put("disclaimer", syntheticTrained
                    ? "Trained on clearly labeled synthetic demonstration data (NOT clinically validated)."
                    : "Trained on local historical reminder data (educational use only).");
            return res;
        } catch (Exception e) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("status", "ERROR");
            err.put("message", e.getMessage());
            return err;
        }
    }

    private void generateSyntheticData(Instances data, int count) {
        Random rng = new Random(2026);
        for (int i = 0; i < count; i++) {
            int hour = rng.nextInt(24);
            int dow = 1 + rng.nextInt(7);
            int missed = rng.nextInt(6);
            double avgDelay = 30 + rng.nextInt(750);
            double adherence = Math.max(0.1, Math.min(1.0, 1.0 - (missed * 0.14) - (rng.nextDouble() * 0.15)));
            int freq = 1 + rng.nextInt(15);

            String risk;
            if (missed >= 3 || adherence < 0.55 || avgDelay > 480) {
                risk = "HIGH";
            } else if (missed >= 1 || adherence < 0.80 || avgDelay > 200 || hour >= 21 || hour <= 6) {
                risk = "MEDIUM";
            } else {
                risk = "LOW";
            }
            data.add(makeInstance(hour, dow, missed, avgDelay, adherence, freq, risk, data));
        }
    }

    private Instance makeInstance(double hour, double dow, double missed, double avgDelay,
                                  double adherence, double freq, String riskLabel, Instances owner) {
        DenseInstance inst = new DenseInstance(7);
        inst.setDataset(owner);
        inst.setValue(0, hour);
        inst.setValue(1, dow);
        inst.setValue(2, missed);
        inst.setValue(3, avgDelay);
        inst.setValue(4, adherence);
        inst.setValue(5, freq);
        if (riskLabel != null) {
            inst.setValue(6, riskLabel);
        } else {
            inst.setMissing(6);
        }
        return inst;
    }

    public synchronized Map<String, Object> predictRisk(int medicineId) {
        List<Map<String, Object>> history = db.getMedicineHistory();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("medicineId", medicineId);
        result.put("modelVersion", MODEL_VERSION);
        result.put("isSyntheticTraining", syntheticTrained);

        if (classifier == null) {
            result.put("predictedRisk", "INSUFFICIENT_DATA");
            result.put("confidence", 0.0);
            result.put("recommendExtraReminder", false);
            result.put("recommendation", "Train the local Edge AI model or collect >= " + MIN_REAL_RECORDS + " reminder records.");
            result.put("accuracyPct", lastAccuracy);
            return result;
        }

        int missedCount = 0;
        double sumDelay = 0;
        int takenCount = 0;
        for (Map<String, Object> row : history) {
            if ("MISSED".equals(String.valueOf(row.get("takenStatus")))) {
                missedCount++;
            } else {
                takenCount++;
                Object d = row.get("responseDelaySeconds");
                if (d instanceof Number n) sumDelay += n.doubleValue();
            }
        }
        int total = missedCount + takenCount;
        double adherence = total > 0 ? (takenCount / (double) total) : 0.85;
        double avgDelay = takenCount > 0 ? (sumDelay / takenCount) : 90.0;

        LocalDateTime now = LocalDateTime.now();
        Instances single = new Instances(datasetHeader, 1);
        Instance inst = makeInstance(now.getHour(), now.getDayOfWeek().getValue(),
                missedCount, avgDelay, adherence, Math.max(1, total), null, single);
        single.add(inst);

        try {
            double predIdx = classifier.classifyInstance(single.firstInstance());
            double[] dist = classifier.distributionForInstance(single.firstInstance());
            String label = datasetHeader.classAttribute().value((int) predIdx);
            double conf = dist[(int) predIdx];
            boolean extra = "HIGH".equals(label) || "MEDIUM".equals(label);

            result.put("predictedRisk", label);
            result.put("confidence", Math.round(conf * 1000.0) / 10.0);
            result.put("recommendExtraReminder", extra);
            result.put("recommendation", extra
                    ? "Recommend scheduling a +10 min follow-up reminder (does NOT alter prescribed dosage/schedule)."
                    : "Current adherence pattern is stable; standard schedule sufficient.");
            result.put("accuracyPct", Math.round(lastAccuracy * 100.0) / 100.0);
            result.put("precisionPct", Math.round(lastPrecision * 100.0) / 100.0);
            result.put("recallPct", Math.round(lastRecall * 100.0) / 100.0);
            result.put("trainingSamples", trainingSampleCount);
            return result;
        } catch (Exception e) {
            result.put("predictedRisk", "INSUFFICIENT_DATA");
            result.put("error", e.getMessage());
            return result;
        }
    }
}
