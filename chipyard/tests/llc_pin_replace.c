#include <stdint.h>

/* 被保护的物理地址。 */
#define PIN_ADDR         ((uintptr_t)0x80010000UL)

/* 当前 LLC 中，相邻同组地址之间的间隔。 */
#define CONFLICT_STRIDE  ((uintptr_t)0x10000UL)

/* 每轮访问 32 个不同的普通缓存行。 */
#define CONFLICT_COUNT   32U

/* 多做几轮，观察持续替换。 */
#define ROUNDS           4U

/*
 * 在波形中辅助区分实验阶段。
 * volatile 保证编译器保留对这个变量的访问。
 */
volatile uint64_t test_phase = 0;

/* 保存读取结果，方便程序结束时输出。 */
volatile uint64_t test_sink = 0;

static inline void memory_fence(void)
{
    __asm__ volatile ("fence rw, rw" ::: "memory");
}

static inline uint64_t load64(uintptr_t address)
{
    return *(volatile uint64_t *)address;
}

int main(void)
{
    uint64_t sum = 0;

    /*
     * 阶段 1：先访问 P。
     * 在波形中确认它已经装入 LLC。
     */
    test_phase = 1;
    memory_fence();
    
    *(volatile uint64_t *)PIN_ADDR = 0x1122334455667788ULL;
    memory_fence();
    sum += load64(PIN_ADDR);

    memory_fence();

    /*
     * 阶段 2：访问同组普通地址。
     * 这一阶段不调用 LLC flush。
     */
    test_phase = 2;
    memory_fence();

    for (unsigned round = 0; round < ROUNDS; ++round) {
        for (unsigned i = 1; i <= CONFLICT_COUNT; ++i) {
            uintptr_t address =
                PIN_ADDR + (uintptr_t)i * CONFLICT_STRIDE;

            sum += load64(address);
        }

        memory_fence();
    }

    /*
     * 阶段 3：替换压力结束。
     * 先在这个时间点检查 P 是否仍然有效。
     */
    test_phase = 3;
    memory_fence();

    /*
     * 阶段 4：最后再次访问 P。
     * 这次读取只能作为辅助观察。
     */
    uint64_t final_p = load64(PIN_ADDR);
    sum += final_p;

    if (final_p != 0x1122334455667788ULL) {
    return 2;
    }

    memory_fence();

    test_sink = sum;
    test_phase = 4;
    memory_fence();

    return 0;
}
