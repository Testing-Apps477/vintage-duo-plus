// The libretro API can add cheats and remove them all, but removing one leaves its last values in the game's memory: a
// 60 fps code would stay on. The core itself puts the old values back when a cheat is turned off; this reaches that.

#include <stdio.h>

#include "device/device.h"
#include "main/cheat.h"
#include "main/main.h"

#ifdef _WIN32
#define EXPORTED __declspec(dllexport)
#else
#define EXPORTED __attribute__((visibility("default")))
#endif

extern struct cheat_ctx g_cheat_ctx;

/* Turns off the cheat retro_cheat_set added as [index], and puts back what it overwrote. Between frames only. */
EXPORTED void retro_gbaduo_cheat_undo(unsigned index)
{
    char name[32];
    snprintf(name, sizeof(name), "cheat_%u", index); /* retro_cheat_set's name for it */
    if (cheat_set_enabled(&g_cheat_ctx, name, 0)) cheat_apply_cheats(&g_cheat_ctx, &g_dev.r4300, ENTRY_VI);
}

/* The app changed the game's code at [address] itself: the core must not go on running what it made of the old code. */
EXPORTED void retro_gbaduo_code_changed(uint32_t address, uint32_t bytes)
{
    invalidate_r4300_cached_code(&g_dev.r4300, address, bytes);
}

/*
 * Whether the console's start-up code is running, after a reset or at power on: it has every kind of interrupt off, which
 * the game turns on. It adds up the game's first megabyte, and stops for good if anything in it was changed.
 */
EXPORTED int retro_gbaduo_starting(void)
{
    return (r4300_cp0_regs(&g_dev.r4300.cp0)[CP0_STATUS_REG] & UINT32_C(0xFF00)) == 0;
}
