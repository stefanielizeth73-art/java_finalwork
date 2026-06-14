@echo off
call compile.bat
if errorlevel 1 exit /b 1
start "client-alice" java -cp out chat.client.ChatClient 127.0.0.1 9000
start "client-bob" java -cp out chat.client.ChatClient 127.0.0.1 9000
start "client-carol" java -cp out chat.client.ChatClient 127.0.0.1 9000
start "client-david" java -cp out chat.client.ChatClient 127.0.0.1 9000
start "client-emma" java -cp out chat.client.ChatClient 127.0.0.1 9000
