@echo off
call compile.bat
if errorlevel 1 exit /b 1
java -cp out chat.client.ChatClient 127.0.0.1 9000
