@echo off
call "C:\Program Files\Microsoft Visual Studio\18\Professional\VC\Auxiliary\Build\vcvars64.bat" >nul
if "%PS4_DEV%"=="" set PS4_DEV=%~dp0..\..\ps4-dev
set SDL=%PS4_DEV%\downloads\SDL2-2.32.10
cl /nologo /std:c++17 /O2 /EHsc /utf-8 /W0 /I"%SDL%\include" /Fobuild\test\ /Fe:build\test\make_icon.exe tests\make_icon.cpp src\images.cpp src\gfx.cpp src\net.cpp src\net_pc.cpp src\util.cpp /link /LIBPATH:"%SDL%\lib\x64" SDL2.lib SDL2main.lib shell32.lib winhttp.lib /SUBSYSTEM:CONSOLE
