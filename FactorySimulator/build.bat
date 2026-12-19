@echo off
setlocal
cd /d "%~dp0"
if not exist out mkdir out
javac -encoding UTF-8 -d out src\factory\*.java
if errorlevel 1 (
  echo [ERROR] Compile failed.
  exit /b 1
)
jar cfe FactorySimulator.jar factory.FactorySimulator -C out .
if errorlevel 1 (
  echo [ERROR] Jar packaging failed.
  exit /b 1
)
echo [OK] Built FactorySimulator.jar
endlocal
