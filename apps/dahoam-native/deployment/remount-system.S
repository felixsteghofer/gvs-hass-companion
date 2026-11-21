/* ARM EABI root-only /system remount. No libc, loader, paths or shell API.
 * argv: ro|rw, decimal existing VFS flags. Linux ARM syscalls: getuid32=199,
 * mount=21, exit=1. Unsupported flag bits and malformed arguments are rejected.
 */
.syntax unified
.arm
.section .text
.global _start
.type _start,%function
_start:
    ldr r0, [sp]
    cmp r0, #3
    bne invalid
    mov r7, #199
    svc #0
    cmp r0, #0
    bne invalid
    ldr r5, [sp, #8]
    ldrb r0, [r5]
    cmp r0, #'r'
    bne invalid
    ldrb r0, [r5, #2]
    cmp r0, #0
    bne invalid
    ldrb r0, [r5, #1]
    mov r6, #0
    cmp r0, #'o'
    moveq r6, #1
    beq mode_valid
    cmp r0, #'w'
    bne invalid
mode_valid:
    ldr r5, [sp, #12]
    ldrb r0, [r5]
    cmp r0, #0
    beq invalid
    mov r3, #0
    mov r1, #10
digit:
    ldrb r0, [r5], #1
    cmp r0, #0
    beq flags_valid
    subs r0, r0, #'0'
    cmp r0, #9
    bhi invalid
    umull r2, r4, r3, r1
    cmp r4, #0
    bne invalid
    adds r3, r2, r0
    bcs invalid
    b digit
flags_valid:
    /* NOSUID|NODEV|NOEXEC|SYNCHRONOUS|MANDLOCK|DIRSYNC|NOATIME|
     * NODIRATIME|RELATIME|STRICTATIME|LAZYTIME. REMOUNT is always forced. */
    ldr r0, =0x03200cde
    bics r0, r3, r0
    bne invalid
    orr r3, r3, #32
    orr r3, r3, r6
    mov r0, #0
    adr r1, system_path
    mov r2, #0
    mov r4, #0
    mov r7, #21
    svc #0
    cmp r0, #0
    rsblt r0, r0, #0
    b exit
invalid:
    mov r0, #2
exit:
    mov r7, #1
    svc #0
system_path:
    .asciz "/system"
.section .note.GNU-stack,"",%progbits
