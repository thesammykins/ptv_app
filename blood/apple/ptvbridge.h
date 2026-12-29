// What the shared planner gives an Apple app. The app supplies the four calls of `Phone` in `bridge.blood`, with the
// signatures below, and copies what it needs within each call, because Blood frees its values afterwards.
#ifndef PTVBRIDGE_H
#define PTVBRIDGE_H

#include <stddef.h>
#include <stdint.h>

// int64_t ptvbridge_next(void);
// int64_t ptvbridge_hear(const uint8_t *url, size_t size);
// void ptvbridge_take(uint8_t *into, size_t size);
// int32_t ptvbridge_answer(const uint8_t *text, size_t size);

/// Answers questions about one timetable on this thread. 1 when there are no more, 2 when it can't read the
/// timetable, and 0 after a trap.
int32_t ptvbridge_run(const uint8_t *_Nonnull pack, size_t size);
/// Answers one question about what leaves close by, or about one line, in little memory. It returns what `ptvbridge_run` does.
int32_t ptvbridge_glance(const uint8_t *_Nonnull pack, size_t size);
/// Takes the steps of making a timetable. 1 when there are no more, and 0 after a trap.
int32_t ptvbridge_prepare(void);

/// A thread enters before it calls any of these, and leaves afterwards. 0 when it could enter.
int32_t blood_thread_enter(void);
void blood_thread_leave(void);
int32_t blood_last_trap_code(void);
const char *_Nullable blood_last_trap_msg(void);

#endif
