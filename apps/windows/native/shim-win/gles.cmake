# Windows has no library of OpenGL ES functions to link: they are asked of the driver by name, with a context current.
# Every function of the header becomes a jump through a table that vdp_gl_resolve fills in.
file(STRINGS "${GLES_INCLUDE}/GLES3/gl32.h" lines REGEX "GL_APICALL .*GL_APIENTRY gl[A-Za-z0-9]+ ")
set(asm ".text\n")
set(names "")
set(count 0)
foreach(line IN LISTS lines)
    string(REGEX REPLACE ".*GL_APIENTRY (gl[A-Za-z0-9]+) .*" "\\1" name "${line}")
    math(EXPR offset "${count} * 8")
    string(APPEND asm ".globl ${name}\n${name}: jmp *vdp_gl_table+${offset}(%rip)\n")
    string(APPEND names "    \"${name}\",\n")
    math(EXPR count "${count} + 1")
endforeach()
file(WRITE "${CMAKE_BINARY_DIR}/gles.S" "${asm}")
file(WRITE "${CMAKE_BINARY_DIR}/gles.c" "#include <EGL/egl.h>
static const char* const names[] = {
${names}};
static int missing(void) { return 0; }
void* vdp_gl_table[${count}] = {[0 ... ${count} - 1] = (void*) missing};
void vdp_gl_resolve(void) {
    for (int i = 0; i < ${count}; i++) {
        void* found = (void*) eglGetProcAddress(names[i]);
        vdp_gl_table[i] = found ? found : (void*) missing;
    }
}
")
