#!/bin/bash
set -e

SRC="src/ImageRenamer.java"
OUT="out"
DIST="dist"
JAR="$DIST/ImageRenamer.jar"

mkdir -p "$OUT"
mkdir -p "$DIST"

echo "Cleaning old classes..."
rm -f "$OUT"/*

echo "Compiling..."
javac --release 17 -d "$OUT" "$SRC"

echo "Creating JAR..."
echo "Main-Class: ImageRenamer" > manifest.txt
jar cfm "$JAR" manifest.txt -C "$OUT" .
rm manifest.txt

echo "Built: $JAR"

echo "Running..."
java -jar "$JAR"
