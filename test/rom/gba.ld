ENTRY(_start)
SECTIONS {
    . = 0x08000000;
    .text : { KEEP(*(.header)) *(.text*) *(.rodata*) }
    /DISCARD/ : { *(.ARM.exidx*) *(.ARM.attributes) *(.comment) }
}
