@echo off
rem Starts Metopsis. Needs Java 25 or later, from JAVA_HOME or the PATH.
setlocal
set "METOPSIS_JAVA=java"
if defined JAVA_HOME set "METOPSIS_JAVA=%JAVA_HOME%\bin\java"
"%METOPSIS_JAVA%" --enable-native-access=ALL-UNNAMED -cp "%~dp0lib\*" com.metopsis.cli.Main %*
exit /b %ERRORLEVEL%
