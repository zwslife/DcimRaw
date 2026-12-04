#pragma once

#include "tone_engine.h"
#include <array>

namespace dcimraw_cube {

struct Axis {
    int low;
    int next;
    float t;
};

inline Axis position(float input, float minimum, float maximum, int size, int stride) {
    const float scaled = std::clamp((input - minimum) / (maximum - minimum), 0.f, 1.f) * (size - 1);
    const int index = static_cast<int>(scaled);
    return {index * stride, std::min(index + 1, size - 1) * stride, scaled - index};
}

inline float lerp(float from, float to, float amount) {
    return from + (to - from) * amount;
}

inline void apply(dcim::ImageView image, int size, const float* domain, const float* nodes, float strength) {
    if (strength == 0.f) return;
    const std::array<int, 3> strides{3, size * 3, size * size * 3};
    std::array<std::array<Axis, 256>, 3> lookup;
    for (int channel = 0; channel < 3; ++channel) {
        for (int value = 0; value < 256; ++value) {
            lookup[channel][value] = position(value / 255.f, domain[channel], domain[channel + 3],
                size, strides[channel]);
        }
    }

    dcim::forRows(image.width, image.height, true, [&](int begin, int end) {
        for (int row = begin; row < end; ++row) {
            auto* pixel = image.data + static_cast<size_t>(row) * image.stride;
            for (int column = 0; column < image.width; ++column, pixel += 4) {
                const int alpha = pixel[3];
                if (alpha == 0) continue;
                auto coordinate = [&](int channel) {
                    return alpha == 255 ? lookup[channel][pixel[channel]] :
                        position(static_cast<float>(pixel[channel]) / alpha, domain[channel],
                            domain[channel + 3], size, strides[channel]);
                };
                // .cube triples are stored with red as the fastest changing input axis.
                const Axis red = coordinate(0), green = coordinate(1), blue = coordinate(2);
                for (int channel = 0; channel < 3; ++channel) {
                    const float* rgb = nodes + channel;
                    auto plane = [&](int z) {
                        return lerp(lerp(rgb[z + green.low + red.low], rgb[z + green.low + red.next], red.t),
                            lerp(rgb[z + green.next + red.low], rgb[z + green.next + red.next], red.t), green.t);
                    };
                    const float graded = lerp(plane(blue.low), plane(blue.next), blue.t);
                    const float mixed = lerp(pixel[channel], graded * alpha, strength);
                    pixel[channel] = static_cast<uint8_t>(std::clamp(mixed, 0.f, static_cast<float>(alpha)) + .5f);
                }
            }
        }
    });
}

}
