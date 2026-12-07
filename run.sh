#!/bin/sh
# Compile et lance le projet (Linux / macOS). "./run.sh bug" = démo soutenance.
mkdir -p out
javac -encoding UTF-8 -d out src/*.java && java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp out Main "$@"
