cmake_minimum_required(VERSION 3.22.1)
project(minehost_jvm C)

add_library(jvmlauncher SHARED jvm_launcher.c)
target_link_libraries(jvmlauncher log dl android)
target_compile_options(jvmlauncher PRIVATE -O2 -fvisibility=hidden)
