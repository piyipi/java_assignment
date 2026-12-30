@echo off
title Library Management System
cd /d "%~dp0"

if not defined JAVA_HOME set "JAVA_HOME=D:\Tools\jdk-17"
if not defined MAVEN_HOME set "MAVEN_HOME=D:\Tools\maven"
if exist "%JAVA_HOME%\bin\java.exe" set "PATH=%JAVA_HOME%\bin;%PATH%"
if exist "%MAVEN_HOME%\bin\mvn.cmd" set "PATH=%MAVEN_HOME%\bin;%PATH%"

if not exist "target\library-management-system.jar" (
    echo Building project, please wait...
    call mvn clean package
    if errorlevel 1 (
        echo Build failed. Check JDK 17 and Maven.
        pause
        exit /b 1
    )
)

java -jar "target\library-management-system.jar"
echo.
pause
