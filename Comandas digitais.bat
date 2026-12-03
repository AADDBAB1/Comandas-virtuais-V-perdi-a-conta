@echo off
chcp 65001 >nul
cd /d "%~dp0"
if not exist out mkdir out
javac -encoding UTF-8 --release 8 -d out Main.java 2>nul
if errorlevel 1 javac -encoding UTF-8 -source 1.8 -target 1.8 -d out Main.java
if errorlevel 1 (
  echo ERRO ao compilar. Verifique se o JDK esta instalado.
  pause
  exit /b 1
)
start "" javaw -cp out Main
