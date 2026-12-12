/* QNX 6.5 loader ABI, based on the supplied in32 entry 0x1006ac.
 * _init_libc receives argc/argv/envp/auxv and the loader cookie (stack arg).
 * This freestanding C program has no executable init/fini arrays.
 */
.syntax unified
.arm
.section .text.start,"ax",%progbits
.global _start
.global _btext
.type _start,%function
_btext:
_start:
    mov r4, r0
    ldr r0, [sp]
    add r1, sp, #4
    add r2, r1, r0, lsl #2
    add r2, r2, #4
    mov r3, r2
1:  ldr r12, [r3], #4
    cmp r12, #0
    bne 1b
    str r4, [sp, #-4]!
    mov r4, r0
    mov r5, r1
    mov r6, r2
    bl _init_libc
    add sp, sp, #4
    mov r0, r4
    mov r1, r5
    mov r2, r6
    bl main
    bl exit
2:  b 2b
.size _start,.-_start
.global _stack
.set _stack,0x80000
.section .note.GNU-stack,"",%progbits
