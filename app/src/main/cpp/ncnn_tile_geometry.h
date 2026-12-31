#pragma once

namespace rcplayer {

constexpr int ncnnInputAlignment(int scale) {
    return scale == 1 || scale == 3 ? 4 : 2;
}

constexpr int alignNcnnInputDimension(int dimension, int scale) {
    const int alignment = ncnnInputAlignment(scale);
    return ((dimension + alignment - 1) / alignment) * alignment;
}

static_assert(alignNcnnInputDimension(37, 2) == 38);
static_assert(alignNcnnInputDimension(37, 4) == 38);
static_assert(alignNcnnInputDimension(37, 1) == 40);
static_assert(alignNcnnInputDimension(37, 3) == 40);

}  // namespace rcplayer
