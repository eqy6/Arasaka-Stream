@echo off
call "C:\Program Files\Microsoft Visual Studio\18\Professional\VC\Auxiliary\Build\vcvars64.bat" >nul
if not exist build\test mkdir build\test
cl /nologo /std:c++17 /O2 /EHsc /utf-8 /W0 /Fobuild\test\ /Fe:build\test\parse_test.exe tests\parse_test.cpp src\site.cpp src\html.cpp src\util.cpp
