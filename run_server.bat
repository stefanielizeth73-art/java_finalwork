@echo off
call compile.bat
if errorlevel 1 exit /b 1
java -cp out chat.server.ChatServer 9000 users.txt
