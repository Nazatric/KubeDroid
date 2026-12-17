cmake_minimum_required(VERSION 3.22.1)
project(kubedroid_pty C)

add_library(kubedroid_pty SHARED kubedroid_pty.c)
target_compile_features(kubedroid_pty PRIVATE c_std_11)
target_compile_options(kubedroid_pty PRIVATE -Wall -Wextra -Werror)
target_link_options(kubedroid_pty PRIVATE "-Wl,-z,max-page-size=16384")
