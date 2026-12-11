#pragma once

#include <cstdint>
#include <string>

namespace OmegaMelonDS {

const std::string& systemDirectory();
void log(int level, const char* message);
void writeSave(const uint8_t* data, uint32_t length, uint32_t offset, uint32_t count);

}
