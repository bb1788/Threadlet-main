#include <stdint.h>

#define PIN_ADDR     ((uintptr_t)0x80010000UL)
#define NORMAL_ADDR  ((uintptr_t)0x80020040UL)

/* 当前仿真器的 LLC Flush64 控制寄存器。 */
#define LLC_FLUSH64  ((uintptr_t)0x02010200UL)

volatile uint64_t test_phase = 0;
volatile uint64_t test_sink = 0;

static inline void memory_fence(void)
{
    __asm__ volatile ("fence iorw, iorw" ::: "memory");
}

static inline uint64_t load64(uintptr_t address)
{
    return *(volatile uint64_t *)address;
}

static inline void llc_flush(uintptr_t address)
{
    memory_fence();

    /*
     * 向控制寄存器写入“要 flush 的物理地址”。
     * 这里不是向 P 或 N 写数据。
     */
    *(volatile uint64_t *)LLC_FLUSH64 = (uint64_t)address;

    memory_fence();
}

int main(void)
{
    uint64_t sum = 0;

    /* 阶段 1：预热，让 P 和 N 进入缓存。 */
    test_phase = 1;
    memory_fence();

    sum += load64(PIN_ADDR);
    sum += load64(NORMAL_ADDR);

    memory_fence();

    /* 阶段 2：请求清除 P，预期被 pin 保护。 */
    test_phase = 2;
    llc_flush(PIN_ADDR);

    /* 阶段 3：请求清除 N，预期正常清除。 */
    test_phase = 3;
    llc_flush(NORMAL_ADDR);

    /* 阶段 4：再次读取，观察缓存命中情况。 */
    test_phase = 4;
    memory_fence();

    sum += load64(PIN_ADDR);
    sum += load64(NORMAL_ADDR);

    test_sink = sum;
    test_phase = 5;
    memory_fence();

    return 0;
}
