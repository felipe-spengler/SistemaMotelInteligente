@echo off
title Sistema Gerente - Motel Inteligente
cd /d "%~dp0"

if not exist "node_modules" (
    echo Instalando dependencias do Sistema Gerente pela primeira vez...
    call npm.cmd install
)

echo Iniciando Sistema Gerente em http://127.0.0.1:4040 ...
start "" /B cmd /c "timeout /t 2 /nobreak >nul && start http://127.0.0.1:4040"
node server.js
pause
