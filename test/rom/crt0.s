    .section .header, "ax"
    .arm
    .global _start
_start:
    b reset
    .space 156
    .ascii "OMNITEST\0\0\0\0"
    .ascii "OMNI"
    .ascii "00"
    .byte 0x96
    .byte 0x00
    .byte 0x00
    .space 7
    .byte 0x00
    .byte 0x00
    .space 2
reset:
    ldr sp, =0x03007F00
    bl main
hang:
    b hang
    .pool
