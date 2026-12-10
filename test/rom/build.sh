#!/bin/sh
set -e
cd "$(dirname "$0")"
CFLAGS="--target=arm-none-eabi -mcpu=arm7tdmi -marm -O2 -ffreestanding -fno-builtin -nostdlib"
clang $CFLAGS -c crt0.s -o crt0.o
clang $CFLAGS -c main.c -o main.o
ld.lld -T gba.ld crt0.o main.o -o omni_test.elf
llvm-objcopy -O binary omni_test.elf omni_test.gba
python3 - <<'PY'
data = bytearray(open("omni_test.gba", "rb").read())
checksum = (-sum(data[0xA0:0xBD]) - 0x19) & 0xFF
data[0xBD] = checksum
while len(data) % 0x100:
    data.append(0)
open("omni_test.gba", "wb").write(data)
PY
rm -f crt0.o main.o omni_test.elf
python3 -c "import zipfile; z = zipfile.ZipFile('omni_test.zip', 'w', zipfile.ZIP_DEFLATED); z.write('omni_test.gba'); z.close()"
