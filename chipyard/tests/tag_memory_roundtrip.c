#include <stdint.h>

#define TEST_ADDR ((uintptr_t)0x80020040UL)
#define CONFLICT_STRIDE ((uintptr_t)0x10000UL)

volatile uint64_t test_phase;
volatile uint64_t first_tag;
volatile uint64_t second_tag;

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

int main(void)
{
    test_phase = 1;
    *(volatile uint64_t *)TEST_ADDR = 0x12345678;
    write_tag(TEST_ADDR, 0xA);
    __asm__ volatile ("fence rw, rw" ::: "memory");

    first_tag = read_tag(TEST_ADDR);
    if (first_tag != 0xA) return 1;

    test_phase = 2;
    for (unsigned i = 1; i <= 32; ++i) {
        uintptr_t address = TEST_ADDR + i * CONFLICT_STRIDE;
        (void)*(volatile uint64_t *)address;
    }
    __asm__ volatile ("fence rw, rw" ::: "memory");

    test_phase = 3;
    second_tag = read_tag(TEST_ADDR);
    if (second_tag != 0xA) return 2;

    test_phase = 4;
    return 0;
}
