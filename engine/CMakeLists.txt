# Clean C++ reimplementation of the swipe engine. No dependencies; builds on the host and with the NDK.
cmake_minimum_required(VERSION 3.22)
project(ninswipe CXX)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

add_library(ninswipe STATIC
    src/accents.cpp src/backspace.cpp src/completion.cpp src/composer.cpp src/context.cpp src/coverage.cpp src/cursor.cpp src/dictionary.cpp src/engine.cpp src/geometry.cpp src/keys.cpp
    src/learning.cpp src/penalty.cpp src/sampler.cpp src/search.cpp src/spacing.cpp src/text.cpp src/timeline.cpp src/typed.cpp src/word_coverage.cpp)
target_include_directories(ninswipe PUBLIC include)
target_compile_features(ninswipe PUBLIC cxx_std_20)
# The original has no fused multiply-add; contraction would change the last bit of the scores.
target_compile_options(ninswipe PUBLIC -ffp-contract=off PRIVATE -Wall -Wextra -Wconversion)

# For Java and Kotlin: android/com/nqind/eighttype/engine/SwipeKeyboard.java
if(ANDROID)
    add_library(ninswipe_jni SHARED android/jni.cpp)
else()
    find_package(JNI QUIET)
    if(JNI_FOUND AND PROJECT_IS_TOP_LEVEL)
        add_library(ninswipe_jni SHARED android/jni.cpp)
        target_include_directories(ninswipe_jni PRIVATE ${JNI_INCLUDE_DIRS})
    endif()
endif()
if(TARGET ninswipe_jni)
    set_target_properties(ninswipe PROPERTIES POSITION_INDEPENDENT_CODE ON CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
    set_target_properties(ninswipe_jni PROPERTIES OUTPUT_NAME ninswipe)
    # Android 15 has devices with pages of 16 KB.
    target_link_libraries(ninswipe_jni PRIVATE ninswipe -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
    target_compile_options(ninswipe PRIVATE -ffunction-sections -fdata-sections)
endif()

if(PROJECT_IS_TOP_LEVEL)
    add_executable(swipe demo/swipe.cpp test/gestures.cpp)
    target_include_directories(swipe PRIVATE test)
    target_link_libraries(swipe PRIVATE ninswipe)

    enable_testing()
    foreach(name standalone composer)
        add_executable(${name}_test test/${name}.cpp test/gestures.cpp)
        target_link_libraries(${name}_test PRIVATE ninswipe)
        add_test(NAME ${name} COMMAND ${name}_test)
    endforeach()

    find_package(Java 11 QUIET COMPONENTS Development Runtime)
    if(TARGET ninswipe_jni AND Java_FOUND AND NOT ANDROID)
        include(UseJava)
        add_jar(swipe_keyboard_test SOURCES android/com/nqind/eighttype/engine/SwipeKeyboard.java test/SwipeKeyboardTest.java ENTRY_POINT SwipeKeyboardTest)
        get_target_property(jar swipe_keyboard_test JAR_FILE)
        add_test(NAME java COMMAND ${Java_JAVA_EXECUTABLE} -Djava.library.path=$<TARGET_FILE_DIR:ninswipe_jni> -jar ${jar})
    endif()
endif()
