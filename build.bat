@echo off
setlocal

set SRC=src\ImageRenamer.java
set OUT=out
set DIST=dist
set JAR=%DIST%\ImageRenamer.jar

if not exist "%OUT%" mkdir "%OUT%"
if not exist "%DIST%" mkdir "%DIST%"

echo Cleaning old classes...
del /q "%OUT%\*.*"

echo Compiling...
javac --release 17 -d "%OUT%" "%SRC%"
if errorlevel 1 (
    echo Compilation failed.
    pause
    exit /b 1
)

echo Creating JAR...
echo Main-Class: ImageRenamer > manifest.txt
jar cfm "%JAR%" manifest.txt -C "%OUT%" .
del manifest.txt

echo Built: %JAR%

echo Running...
java -jar "%JAR%"

pause
endlocal
