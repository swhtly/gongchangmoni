@echo off
setlocal
cd /d "%~dp0"
if not exist out\factory\SelfTest.class (
  call build.bat
  if errorlevel 1 exit /b 1
)
java -cp out factory.FactorySimulator --selftest
endlocal
