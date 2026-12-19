@echo off
setlocal
cd /d "%~dp0"
if not exist FactorySimulator.jar (
  call build.bat
  if errorlevel 1 exit /b 1
)
java -jar FactorySimulator.jar %*
endlocal
