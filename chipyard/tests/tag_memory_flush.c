#include <stdint.h>

#define TEST_ADDR ((uintptr_t)0x80050040UL)
#define LLC_FLUSH64 ((uintptr_t)0x02010200UL)
#define CONFLICT_STRIDE ((uintptr_t)0x10000UL)

volatile uint64_t test_phase;
volatile uint64_t observed[8];

static inline void memory_fence(void)
{
    __asm__ volatile ("fence iorw, iorw" ::: "memory");
}

static inline void write_tag(uintptr_t address, uint64_t tag)
{
    __asm__ volatile (
        "mv a0, %0\n"
        "mv a1, %1\n"
        ".word 0x00b57023\n"
        :
        : "r"(address), "r"(tag)
        : "a0", "a1", "memory"
    );
}

static inline uint64_t read_tag(uintptr_t address)
{
    uint64_t result;
    __asm__ volatile (
        "mv a0, %1\n"
        ".word 0x00057503\n"
        "mv %0, a0\n"
        : "=r"(result)
        : "r"(address)
        : "a0", "memory"
    );
    return result;
}

static void llc_flush(uintptr_t address)
{
    memory_fence();
    *(volatile uint64_t *)LLC_FLUSH64 = (uint64_t)address;
    memory_fence();
}

static void evict_l1_set(void)
{
    for (unsigned round = 0; round < 4; ++round) {
        for (unsigned i = 1; i <= 32; ++i) {
            uintptr_t address = TEST_ADDR + (uintptr_t)i * CONFLICT_STRIDE;
            (void)*(volatile uint64_t *)address;
        }
        memory_fence();
    }
}

int main(void)
{
    test_phase = 1;
    *(volatile uint64_t *)TEST_ADDR = 0x12345678UL;
    write_tag(TEST_ADDR, 0xa);
    memory_fence();
    observed[0] = read_tag(TEST_ADDR);
    if (observed[0] != 0xa) return 1;

    test_phase = 2;
    llc_flush(TEST_ADDR);
    evict_l1_set();
    observed[1] = read_tag(TEST_ADDR);
    if (observed[1] != 0xa) return 2;

    test_phase = 3;
    write_tag(TEST_ADDR, 0);
    memory_fence();
    observed[2] = read_tag(TEST_ADDR);
    if (observed[2] != 0) return 3;

    test_phase = 4;
    llc_flush(TEST_ADDR);
    evict_l1_set();
    observed[3] = read_tag(TEST_ADDR);
    if (observed[3] != 0) return 4;

    test_phase = 5;
    write_tag(TEST_ADDR, 0x5);
    memory_fence();
    llc_flush(TEST_ADDR);
    evict_l1_set();
    observed[4] = read_tag(TEST_ADDR);
    if (observed[4] != 0x5) return 5;

    test_phase = 6;
    observed[5] = *(volatile uint64_t *)TEST_ADDR;
    if (observed[5] != 0x12345678UL) return 6;

    test_phase = 7;
    // 64 KiB spacing maps tag-table blocks to the same tag-cache set.
    // More than four dirty entries force replacement in the four-way tag cache.
    for (unsigned i = 1; i <= 8; ++i) {
        uintptr_t address = TEST_ADDR + (uintptr_t)i * CONFLICT_STRIDE;
        *(volatile uint64_t *)address = (uint64_t)(0x100 + i);
        write_tag(address, (uint64_t)(i + 1));
        memory_fence();
        llc_flush(address);
    }

    test_phase = 8;
    evict_l1_set();
    observed[6] = read_tag(TEST_ADDR);
    if (observed[6] != 0x5) return 7;

    observed[7] = read_tag(TEST_ADDR + 8UL * CONFLICT_STRIDE);
    if (observed[7] != 9) return 8;

    test_phase = 9;
    return 0;
}
