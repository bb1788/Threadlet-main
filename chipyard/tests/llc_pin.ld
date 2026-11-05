OUTPUT_ARCH("riscv")
ENTRY(_start)

MEMORY
{
    PROGRAM (rwx) : ORIGIN = 0x80000000, LENGTH = 32K
}

SECTIONS
{
    .text :
    {
        KEEP(*(.text.init))
        *(.text .text.*)
    } > PROGRAM

    .rodata :
    {
        *(.rodata .rodata.*)
        *(.srodata .srodata.*)
    } > PROGRAM

    .tohost ALIGN(64) :
    {
        KEEP(*(.tohost))
    } > PROGRAM

    .data :
    {
        . = ALIGN(8);
        __global_pointer$ = . + 0x800;

        *(.data .data.*)
        *(.sdata .sdata.*)
    } > PROGRAM

    .bss (NOLOAD) :
    {
        . = ALIGN(8);
        __bss_start = .;

        *(.sbss .sbss.*)
        *(.bss .bss.*)
        *(COMMON)

        . = ALIGN(8);
        __bss_end = .;
    } > PROGRAM

    __program_end = .;

    __stack_bottom = 0x80008000;
    __stack_top = 0x8000F000;

    ASSERT(__program_end <= __stack_bottom,
           "Program overlaps reserved stack space")
}
