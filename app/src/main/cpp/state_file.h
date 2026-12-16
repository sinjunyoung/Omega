#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

struct StateBuffer {
    uint8_t* data = nullptr;
    size_t size = 0;
    size_t used = 0;
};

StateBuffer* allocateStateBuffer(size_t size);
void trimStateBuffer(StateBuffer* state);
void freeStateBuffer(StateBuffer* state);
bool writeStateFile(const StateBuffer* state, const std::string& path);
StateBuffer* readStateFile(const std::string& path);
