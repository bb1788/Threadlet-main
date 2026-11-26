#include <stdint.h>

#define TEST_ADDR ((uintptr_t)0x80020040UL)
#define NEIGHBOR_ADDR (TEST_ADDR + 8UL)
#define CONFLICT_STRIDE ((uintptr_t)0x10000UL)
#define LINE_END_ADDR ((uintptr_t)0x80030038UL)
#define NEXT_LINE_ADDR ((uintptr_t)0x80030040UL)
#define PAGE_END_ADDR ((uintptr_t)0x80040ff8UL)
#define NEXT_PAGE_ADDR ((uintptr_t)0x80041000UL)

volatile uint64_t test_phase;
volatile uint64_t observed[16];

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

static inline void memory_fence(void)
{
    __asm__ volatile ("fence rw, rw" ::: "memory");
}

static void pressure_same_set(void)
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
    *(volatile uint64_t *)NEIGHBOR_ADDR = 0x87654321UL;
    write_tag(TEST_ADDR, 0xA);
    memory_fence();
    observed[0] = read_tag(TEST_ADDR);
    observed[1] = read_tag(NEIGHBOR_ADDR);
    if (observed[0] != 0xA) return 1;

    test_phase = 2;
    pressure_same_set();
    observed[2] = read_tag(TEST_ADDR);
    if (observed[2] != 0xA) return 2;

    test_phase = 3;
    write_tag(TEST_ADDR, 0);
    memory_fence();
    observed[3] = read_tag(TEST_ADDR);
    if (observed[3] != 0) return 3;

    test_phase = 4;
    pressure_same_set();
    observed[4] = read_tag(TEST_ADDR);
    if (observed[4] != 0) return 4;

    test_phase = 5;
    write_tag(NEIGHBOR_ADDR, 0x5);
    memory_fence();
    observed[5] = read_tag(NEIGHBOR_ADDR);
    observed[6] = read_tag(TEST_ADDR);
    if (observed[5] != 0x5 || observed[6] != 0) return 5;

    test_phase = 6;
    pressure_same_set();
    observed[7] = read_tag(NEIGHBOR_ADDR);
    if (observed[7] != 0x5) return 6;

    test_phase = 7;
    if (observed[1] != 0) return 7;

    // Partial data stores must not change the tags of either word.
    *(volatile uint8_t *)(TEST_ADDR + 3UL) = 0x5a;
    *(volatile uint16_t *)(NEIGHBOR_ADDR + 2UL) = 0x1234;
    memory_fence();
    observed[8] = read_tag(TEST_ADDR);
    observed[9] = read_tag(NEIGHBOR_ADDR);
    if (observed[8] != 0 || observed[9] != 0x5) return 8;

    test_phase = 8;
    // These words lie on opposite sides of a 64-byte cache-line boundary.
    write_tag(LINE_END_ADDR, 0x3);
    write_tag(NEXT_LINE_ADDR, 0xc);
    memory_fence();
    observed[10] = read_tag(LINE_END_ADDR);
    observed[11] = read_tag(NEXT_LINE_ADDR);
    if (observed[10] != 0x3 || observed[11] != 0xc) return 9;

    test_phase = 9;
    // These words lie on opposite sides of a 4 KiB page boundary.
    write_tag(PAGE_END_ADDR, 0x6);
    write_tag(NEXT_PAGE_ADDR, 0x9);
    memory_fence();
    observed[12] = read_tag(PAGE_END_ADDR);
    observed[13] = read_tag(NEXT_PAGE_ADDR);
    if (observed[12] != 0x6 || observed[13] != 0x9) return 10;

    test_phase = 10;
    pressure_same_set();
    observed[14] = read_tag(LINE_END_ADDR);
    observed[15] = read_tag(NEXT_LINE_ADDR);
    if (observed[14] != 0x3 || observed[15] != 0xc) return 11;

    test_phase = 11;
    return 0;
}
