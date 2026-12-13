cmake_minimum_required(VERSION 3.24)
project(AnixQDesktop VERSION 1.1.10 LANGUAGES CXX)

find_package(Qt6 6.8 REQUIRED COMPONENTS Quick QuickControls2 OpenGL Network)
qt_standard_project_setup(REQUIRES 6.8)
find_path(MPV_INCLUDE_DIR NAMES mpv/client.h REQUIRED)

qt_add_executable(AnixQ WIN32 src/main.cpp src/player.cpp src/player.hpp src/service.cpp src/service.hpp src/updater.cpp src/updater.hpp)
set_target_properties(AnixQ PROPERTIES RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/bin")
target_compile_definitions(AnixQ PRIVATE ANIXQ_VERSION="${PROJECT_VERSION}")
set_source_files_properties(packaging/install-update.ps1 PROPERTIES QT_RESOURCE_ALIAS install-update.ps1)
qt_add_resources(AnixQ "update_installer" PREFIX "/anixq" FILES packaging/install-update.ps1)
target_compile_features(AnixQ PRIVATE cxx_std_20)
target_include_directories(AnixQ PRIVATE "${MPV_INCLUDE_DIR}")
target_link_libraries(AnixQ PRIVATE Qt6::Quick Qt6::QuickControls2 Qt6::OpenGL Qt6::Network)
set_source_files_properties(../src/icon.png PROPERTIES QT_RESOURCE_ALIAS anixq.png)
qt_add_resources(AnixQ "app_icon" PREFIX "/" FILES ../src/icon.png)
qt_add_qml_module(AnixQ URI AnixQ.Desktop VERSION 1.0
  QML_FILES qml/Main.qml qml/PlayerPage.qml qml/Poster.qml qml/Glyph.qml qml/FilmButton.qml qml/PlaybackChoices.js qml/DesktopState.js qml/CinemaMode.qml qml/ShikiShelf.qml qml/TitleShelf.qml
    qml/DesktopRemote.qml qml/TimelinePreview.qml qml/VoiceComparison.qml)
