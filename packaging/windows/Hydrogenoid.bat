@echo off
rem Hydrogenoid - lancement de la version portable Windows.
set "H2DIR=%~dp0"
start "" "%H2DIR%runtime\bin\javaw.exe" -Dfile.encoding=UTF-8 -Dsun.java2d.uiScale.enabled=true "-Dcompose.application.resources.dir=%H2DIR%resources" -cp "%H2DIR%app\*" org.hydrogenoid.desktop.MainKt
