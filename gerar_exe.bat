@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
cd /d "%~dp0"
set "LOG=%~dp0log_erro.txt"
set "PF86=%ProgramFiles(x86)%"
set "PF64=%ProgramFiles%"

echo ==========================================
echo   Gerando Comandas (compativel com Java 8, 32 e 64 bits)
echo ==========================================
echo Pasta atual: %CD%
echo.

if not exist Main.java (
  echo ERRO: o arquivo Main.java nao esta nesta pasta.
  pause
  exit /b 1
)

rem ---------- localizar o JDK (javac + jar) ----------
set "JBIN="
set "FOUND="

where javac >nul 2>nul
if not errorlevel 1 (
  where jar >nul 2>nul
  if not errorlevel 1 set "FOUND=1"
)

if not defined FOUND if defined JAVA_HOME (
  if exist "%JAVA_HOME%\bin\javac.exe" (
    set "JBIN=%JAVA_HOME%\bin\"
    set "FOUND=1"
  )
)

if not defined FOUND (
  for %%B in ("%PF64%" "%PF86%") do (
    for %%V in ("Java" "Eclipse Adoptium" "Microsoft" "Amazon Corretto" "Zulu" "BellSoft" "OpenJDK") do (
      if exist "%%~B\%%~V" (
        for /d %%D in ("%%~B\%%~V\*") do (
          if exist "%%~D\bin\javac.exe" (
            set "JBIN=%%~D\bin\"
            set "FOUND=1"
          )
        )
      )
    )
  )
)

if not defined FOUND (
  echo ERRO: JDK nao encontrado.
  echo Instale o JDK 8 ou superior ^(32 ou 64 bits^) e tente de novo.
  echo Obs.: so o JRE nao serve para compilar.
  pause
  exit /b 1
)

echo JDK encontrado:
"%JBIN%javac" -version
echo.

rem ---------- limpar ----------
if exist out rmdir /s /q out
if exist build rmdir /s /q build
if exist dist rmdir /s /q dist
mkdir out
mkdir build
mkdir dist

rem ---------- compilar (alvo Java 8) ----------
echo [1/3] Compilando...
"%JBIN%javac" -encoding UTF-8 --release 8 -d out Main.java > "%LOG%" 2>&1
if errorlevel 1 (
  "%JBIN%javac" -encoding UTF-8 -source 1.8 -target 1.8 -d out Main.java > "%LOG%" 2>&1
  if errorlevel 1 (
    echo.
    echo ERRO ao compilar:
    type "%LOG%"
    pause
    exit /b 1
  )
)

rem ---------- jar ----------
echo [2/3] Criando Comandas.jar...
"%JBIN%jar" cfe build\Comandas.jar Main -C out . > "%LOG%" 2>&1
if errorlevel 1 (
  echo.
  echo ERRO ao criar o jar:
  type "%LOG%"
  pause
  exit /b 1
)
copy /y build\Comandas.jar dist\Comandas.jar >nul

> "dist\Abrir Comandas.bat" echo @echo off
>> "dist\Abrir Comandas.bat" echo cd /d "%%~dp0"
>> "dist\Abrir Comandas.bat" echo start "" javaw -jar Comandas.jar

rem ---------- exe (opcional: precisa do jpackage, JDK 14+) ----------
echo [3/3] Tentando gerar o .exe ^(opcional^)...
set "JP="
if exist "%JBIN%jpackage.exe" set "JP=%JBIN%jpackage"
if not defined JP if not defined JBIN (
  where jpackage >nul 2>nul
  if not errorlevel 1 set "JP=jpackage"
)

if defined JP (
  "%JP%" --type app-image --input build --main-jar Comandas.jar --main-class Main --name Comandas --dest dist > "%LOG%" 2>&1
  if errorlevel 1 (
    echo Nao foi possivel gerar o .exe. Use o Comandas.jar ^(veja abaixo^).
    type "%LOG%"
  ) else (
    echo .exe gerado em dist\Comandas\Comandas.exe
  )
) else (
  echo jpackage nao disponivel ^(JDK 8 a 13^). Sera usado o Comandas.jar.
)

del "%LOG%" >nul 2>nul
echo.
echo ==========================================
echo Pronto!
echo  - dist\Comandas.jar        ^(roda em qualquer Java 8+ de 32 ou 64 bits^)
echo  - dist\Abrir Comandas.bat  ^(duplo clique para abrir o programa^)
echo  - dist\Comandas\Comandas.exe ^(somente se o jpackage estava disponivel^)
echo ==========================================
pause
