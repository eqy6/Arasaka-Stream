@echo off
rem Version de test PC (meme code que la PS4, SDL2 + WinHTTP)
call "C:\Program Files\Microsoft Visual Studio\18\Professional\VC\Auxiliary\Build\vcvars64.bat" >nul
if "%PS4_DEV%"=="" set PS4_DEV=%~dp0..\..\ps4-dev
set SDL=%PS4_DEV%\downloads\SDL2-2.32.10
if not exist build\pc mkdir build\pc
cl /nologo /std:c++17 /O2 /EHsc /utf-8 /W3 /wd4244 /wd4267 /wd4996 /wd4305 /D_CRT_SECURE_NO_WARNINGS /I"%SDL%\include" /Fobuild\pc\ /Fe:build\pc\Arasaka.exe src\*.cpp /link /LIBPATH:"%SDL%\lib\x64" SDL2.lib SDL2main.lib shell32.lib winhttp.lib /SUBSYSTEM:CONSOLE
if errorlevel 1 exit /b 1
copy /y "%SDL%\lib\x64\SDL2.dll" build\pc\ >nul
