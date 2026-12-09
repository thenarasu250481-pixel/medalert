@echo off
cd /d "%~dp0\.."
java -Dmedalert.rmi.port=1099 -Dmedalert.http.port=8080 -cp "java-backend\lib\*;java-backend\out" com.medalert.rmi.MedAlertServer
pause
