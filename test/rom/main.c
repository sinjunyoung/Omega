#define REG_DISPCNT (*(volatile unsigned short*)0x04000000)
#define REG_VCOUNT (*(volatile unsigned short*)0x04000006)
#define REG_KEYINPUT (*(volatile unsigned short*)0x04000130)
#define VRAM ((volatile unsigned short*)0x06000000)

#define WIDTH 240
#define HEIGHT 160
#define BOX 16
#define BOX_Y 72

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
    int pos = 0;
    for (;;) {
        while (REG_VCOUNT >= 160) {}
        while (REG_VCOUNT < 160) {}
        fill_box(pos, 0, 1);
        pos = (pos + 1) % (WIDTH - BOX);
        unsigned short keys = REG_KEYINPUT;
        unsigned short color = (keys & 1) == 0 ? 0x03FF : 0x7FFF;
        fill_box(pos, color, 0);
    }
}
