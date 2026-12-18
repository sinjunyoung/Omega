#define REG_DISPCNT (*(volatile unsigned short*)0x04000000)
#define REG_VCOUNT (*(volatile unsigned short*)0x04000006)
#define REG_KEYINPUT (*(volatile unsigned short*)0x04000130)
#define VRAM ((volatile unsigned short*)0x06000000)
// Cartridge SRAM is on an 8-bit bus: byte accesses only. mGBA takes the game for an SRAM game on the first access.
#define SRAM ((volatile unsigned char*)0x0E000000)

#define WIDTH 240
#define HEIGHT 160
#define BOX 16
#define BOX_Y 72
#define MAGENTA 0x7C1F

static const char MARK[4] = {'O', 'M', 'G', '1'};

static int sram_marked(void) {
    for (int i = 0; i < 4; ++i) {
        if (SRAM[i] != MARK[i]) return 0;
    }
    return 1;
}

static void sram_mark(void) {
    for (int i = 0; i < 4; ++i) SRAM[i] = MARK[i];
}

static unsigned short background(int x) {
    if (x < 80) return 0x001F;
    if (x < 160) return 0x03E0;
    return 0x7C00;
}

static void fill_box(int left, unsigned short color, int use_background) {
    for (int y = BOX_Y; y < BOX_Y + BOX; ++y) {
        for (int x = left; x < left + BOX; ++x) {
            VRAM[y * WIDTH + x] = use_background ? background(x) : color;
        }
    }
}

int main(void) {
    REG_DISPCNT = 0x0403;
    for (int y = 0; y < HEIGHT; ++y) {
        for (int x = 0; x < WIDTH; ++x) {
            VRAM[y * WIDTH + x] = background(x);
        }
    }
    // A magenta square in the top left corner shows that the game found its save from an earlier run: the host
    // wrote SRAM to the .srm file when the game was closed and loaded it back before this one started.
    if (sram_marked()) {
        for (int y = 0; y < BOX; ++y) {
            for (int x = 0; x < BOX; ++x) {
                VRAM[y * WIDTH + x] = MAGENTA;
            }
        }
    }
    int marked = 0;
    int pos = 0;
    for (;;) {
        while (REG_VCOUNT >= 160) {}
        while (REG_VCOUNT < 160) {}
        fill_box(pos, 0, 1);
        pos = (pos + 1) % (WIDTH - BOX);
        unsigned short keys = REG_KEYINPUT;
        unsigned short color = (keys & 1) == 0 ? 0x03FF : 0x7FFF;
        if ((keys & 1) == 0 && !marked) {
            sram_mark();
            marked = 1;
        }
        fill_box(pos, color, 0);
    }
}
