LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := kubedroid-pty
LOCAL_SRC_FILES := terminal_pty.c
LOCAL_CFLAGS := -Wall -Wextra
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)
