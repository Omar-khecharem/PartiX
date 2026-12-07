@echo off
REM Compile et lance le projet (Windows). "run.bat bug" = demo soutenance.
chcp 65001 > nul
if not exist out mkdir out
javac -encoding UTF-8 -d out src\*.java && java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp out Main %*
