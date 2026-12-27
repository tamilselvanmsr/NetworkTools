LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := pty
LOCAL_SRC_FILES := pty.c
LOCAL_CFLAGS := -std=c17 -Os -Wall -Wextra -Wno-unused-parameter -Werror -fvisibility=hidden
LOCAL_LDFLAGS := -Wl,--gc-sections -Wl,-z,max-page-size=16384
include $(BUILD_SHARED_LIBRARY)
