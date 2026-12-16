import sys

LEAD_MIN, LEAD_MAX = 0x81, 0xFE
TRAIL_MIN, TRAIL_MAX = 0x41, 0xFE

values = []
for lead in range(LEAD_MIN, LEAD_MAX + 1):
    for trail in range(TRAIL_MIN, TRAIL_MAX + 1):
        try:
            text = bytes([lead, trail]).decode("cp949")
            values.append(ord(text) if len(text) == 1 and ord(text) <= 0xFFFF else 0)
        except UnicodeDecodeError:
            values.append(0)

with open(sys.argv[1], "w") as out:
    out.write("#ifndef ZIP_CP949_TABLE_H\n#define ZIP_CP949_TABLE_H\n\n")
    out.write(f"#define ZIP_CP949_LEAD_MIN 0x{LEAD_MIN:02X}\n#define ZIP_CP949_LEAD_MAX 0x{LEAD_MAX:02X}\n")
    out.write(f"#define ZIP_CP949_TRAIL_MIN 0x{TRAIL_MIN:02X}\n#define ZIP_CP949_TRAIL_MAX 0x{TRAIL_MAX:02X}\n")
    out.write(f"#define ZIP_CP949_TRAIL_COUNT {TRAIL_MAX - TRAIL_MIN + 1}\n\n")
    out.write("static const PHYSFS_uint16 zip_cp949_table[] = {\n")
    for i in range(0, len(values), 16):
        out.write("    " + ", ".join(f"0x{v:04X}" for v in values[i:i + 16]) + ",\n")
    out.write("};\n\n#endif\n")
