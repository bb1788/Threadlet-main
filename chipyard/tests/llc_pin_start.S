    .section .text.init, "ax"
    .globl _start

_start:
    /* 当前测试只让 hart 0 执行。 */
    csrr t0, mhartid
    bnez t0, .Lpark

    /* 测试期间关闭机器模式中断。 */
    csrw mie, zero
    csrci mstatus, 8

    /* 异常发生时，进入我们自己的处理入口。 */
    la t0, .Ltrap
    csrw mtvec, t0

    /*
     * 设置全局指针。
     * norelax 防止链接器把初始化指令改成依赖旧 gp 的形式。
     */
    .option push
    .option norelax
    la gp, __global_pointer$
    .option pop

    /* 设置栈顶，由下一步的链接脚本提供地址。 */
    la sp, __stack_top

    /* 清零 C 程序的 BSS 区域。 */
    la t0, __bss_start
    la t1, __bss_end

.Lclear_bss:
    bgeu t0, t1, .Lrun_main
    sd zero, 0(t0)
    addi t0, t0, 8
    j .Lclear_bss

.Lrun_main:
    /* 调用 C 文件里的 main()。 */
    call main

    /*
     * 将 main 返回值编码为 HTIF 退出状态：
     * 返回 0 -> 写入 1，表示正常结束。
     * 返回非零 -> 写入对应的失败状态。
     */
    slli a0, a0, 1
    ori a0, a0, 1
    j .Lfinish

    /* 直接模式异常入口要求至少 4 字节对齐。 */
    .balign 4
.Ltrap:
    /*
     * 发生异常时保存现场，便于后续排查。
     */
    la t0, trap_mcause
    csrr t1, mcause
    sd t1, 0(t0)

    la t0, trap_mepc
    csrr t1, mepc
    sd t1, 0(t0)

    la t0, trap_mtval
    csrr t1, mtval
    sd t1, 0(t0)

    /* 写入 3，表示失败编号 1。 */
    li a0, 3

.Lfinish:
    fence rw, rw
    la t0, tohost
    sd a0, 0(t0)
    fence rw, rw

.Lpark:
    j .Lpark

    /*
     * 仿真宿主通过这些符号与被测程序通信。
     * 两个变量分别按 64 字节对齐。
     */
    .section .tohost, "aw"
    .balign 64
    .globl tohost
tohost:
    .dword 0

    .balign 64
    .globl fromhost
fromhost:
    .dword 0

    /* 异常记录区，启动时随 BSS 一起清零。 */
    .section .bss, "aw", @nobits
    .balign 8

    .globl trap_mcause
trap_mcause:
    .zero 8

    .globl trap_mepc
trap_mepc:
    .zero 8

    .globl trap_mtval
trap_mtval:
    .zero 8
