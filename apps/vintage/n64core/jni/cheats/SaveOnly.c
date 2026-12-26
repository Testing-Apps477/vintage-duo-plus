/*
 * Saving a state must not run the game. The N64 core saves between two of the game's interrupts and then used to go on
 * to the end of the next frame before it returned to retro_serialize. Rewind saves a state every four frames, so games ran
 * five frames in the time of four: a quarter too fast, with a quarter too much sound, which was cut and crackled. The
 * core's calls of savestates_save come here instead (the linker's --wrap, see Android.mk and the Windows version's
 * cores.sh), and return as soon as it is done.
 */
int __real_savestates_save(void);
void retro_return(void);

int __wrap_savestates_save(void) {
    int result = __real_savestates_save();
    retro_return();
    return result;
}
