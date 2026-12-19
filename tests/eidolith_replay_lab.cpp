// SPDX-License-Identifier: Apache-2.0
#include "eidolith_chunk_copy_plan.hpp"
#include "eidolith_frame_v1.h"

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
using Bytes = std::vector<std::uint8_t>;
using namespace eidolith::chunk_copy;

void require(bool ok, const std::string& message) {
    if (!ok) throw std::runtime_error(message);
}

std::uint16_t read_u16(const Bytes& bytes, std::size_t offset) {
    require(offset + 2 <= bytes.size(), "short u16 in EDF1");
    return static_cast<std::uint16_t>(bytes[offset]) |
           static_cast<std::uint16_t>(bytes[offset + 1] << 8u);
}

std::int32_t read_i32(const Bytes& bytes, std::size_t offset) {
    require(offset + 4 <= bytes.size(), "short i32 in EDL1/EDF1");
    const auto bits = static_cast<std::uint32_t>(bytes[offset]) |
                      (static_cast<std::uint32_t>(bytes[offset + 1]) << 8u) |
                      (static_cast<std::uint32_t>(bytes[offset + 2]) << 16u) |
                      (static_cast<std::uint32_t>(bytes[offset + 3]) << 24u);
    return static_cast<std::int32_t>(bits);
}

std::uint16_t edl_u16(const Bytes& bytes, std::size_t offset) {
    return read_u16(bytes, offset);
}

std::uint8_t reference_material(std::uint8_t tile, std::uint8_t ore) {
    switch (tile) {
    case 0:
        if (ore == 0) return 0; // Air
        break;
    case 1:
        if (ore == 0) return 1; // Moss
        break;
    case 2:
        if (ore == 0) return 2; // Earth
        break;
    case 3:
        if (ore == 0) return 3; // Stone
        break;
    case 4:
        if (ore == 0) return 3; // Concealed Lumen resolves to Stone.
        if (ore == 1) return 5; // Natural Lumen.
        if (ore == 2) return 6; // Installed Lumen.
        break;
    case 5:
        if (ore == 0) return 4; // Bedrock.
        break;
    default:
        break;
    }
    throw std::runtime_error("fixture contains an invalid tile/ore pair");
}

const char* material_name(std::uint8_t id) {
    switch (id) {
    case 0: return "Air";
    case 1: return "Moss";
    case 2: return "Earth";
    case 3: return "Stone";
    case 4: return "Bedrock";
    case 5: return "NaturalLumen";
    case 6: return "InstalledLumen";
    default: return "Invalid";
    }
}

std::int32_t chunk_coordinate(std::int32_t world) {
    auto quotient = world / 32;
    if (world % 32 < 0) --quotient;
    return quotient;
}

[[noreturn]] void material_mismatch(const std::string& frame, std::int32_t x,
                                    std::int32_t y, std::uint8_t expected,
                                    std::uint8_t actual) {
    throw std::runtime_error(
        "EIDOLITH_REPLAY_MISMATCH frame=" + frame + " world=(" + std::to_string(x) + ", " +
        std::to_string(y) + ") chunk=(" + std::to_string(chunk_coordinate(x)) + ", " +
        std::to_string(chunk_coordinate(y)) + ") material expected=" + material_name(expected) +
        " actual=" + material_name(actual));
}

Bytes read_file(const std::filesystem::path& path, std::size_t maximum) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    require(input.good(), "cannot open replay packet " + path.string());
    const auto length = input.tellg();
    require(length >= 16 && static_cast<std::uint64_t>(length) <= maximum,
            "replay packet has invalid bounded length " + path.string());
    input.seekg(0);
    Bytes bytes(static_cast<std::size_t>(length));
    input.read(reinterpret_cast<char*>(bytes.data()), length);
    require(input.good() || input.eof(), "short replay packet read " + path.string());
    require(static_cast<std::size_t>(input.gcount()) == bytes.size(), "truncated replay packet");
    return bytes;
}

std::vector<std::string> frame_names(const std::filesystem::path& directory) {
    std::ifstream input(directory / "frames.lst");
    require(input.good(), "missing replay frames.lst");
    std::vector<std::string> names;
    std::string name;
    while (input >> name) {
        require(names.size() < 64, "replay frame list exceeds 64 entries");
        require(!name.empty() && name.find_first_not_of(
                    "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-") == std::string::npos,
                "unsafe replay frame name");
        names.push_back(name);
    }
    require(input.eof() && !names.empty(), "invalid replay frame list");
    return names;
}

void check_chunk_copy(const std::string& frame, const Bytes& packet,
                      const Bytes& output, std::size_t width, std::size_t height,
                      std::size_t material_offset, std::uint64_t& plans) {
    for (std::size_t top = 0; top < height; top += chunkTiles) {
        for (std::size_t left = 0; left < width; left += chunkTiles) {
            std::array<std::int32_t, slotCount> ids{};
            ids.fill(-1);
            std::size_t expected_count = 0;
            for (std::size_t y = 0; y < chunkTiles && top + y < height; ++y) {
                for (std::size_t x = 0; x < chunkTiles && left + x < width; ++x) {
                    const auto local = (top + y) * width + left + x;
                    const auto material = output[material_offset + local];
                    if (material != 0) {
                        ids[y * chunkTiles + x] = material;
                        ++expected_count;
                    }
                }
            }
            Plan plan{};
            require(eidolith::chunk_copy::plan(ids.data(), ids.size(), atlasWidth, atlasHeight,
                                               chunkSide, chunkSide, plan),
                    "C++ chunk copy planner rejected frame " + frame);
            require(plan.count == expected_count,
                    "C++ chunk copy count mismatch in frame " + frame);
            std::size_t cursor = 0;
            for (std::size_t slot = 0; slot < slotCount; ++slot) {
                if (ids[slot] < 0) continue;
                const auto box = plan.boxes[cursor++];
                const auto source_id = ids[slot];
                const auto expected_src_x = (source_id % atlasCols) * tile;
                const auto expected_src_y = (source_id / atlasCols) * tile;
                const auto expected_dst_x = static_cast<std::int32_t>(slot % chunkTiles) * tile;
                const auto expected_dst_y = static_cast<std::int32_t>(slot / chunkTiles) * tile;
                require(box.srcX == expected_src_x && box.srcY == expected_src_y &&
                            box.dstX == expected_dst_x && box.dstY == expected_dst_y,
                        "C++ chunk copy placement mismatch in frame " + frame);
            }
            ++plans;
        }
    }
    (void)packet;
}

void replay_frame(const std::string& name, const std::filesystem::path& directory,
                  std::uint64_t& chunks, std::uint64_t& hidden_lumen,
                  std::uint64_t& revealed_lumen, std::uint64_t& wide_dense_cells) {
    const auto packet = read_file(directory / (name + ".edl1"), EIDOLITH_FRAME_V1_MAX_INPUT);
    require(packet.size() >= 16 && packet[0] == 'E' && packet[1] == 'D' &&
                packet[2] == 'L' && packet[3] == '1',
            "invalid EDL1 packet in frame " + name);
    const std::size_t width = edl_u16(packet, 4);
    const std::size_t height = edl_u16(packet, 6);
    const auto left = read_i32(packet, 8);
    const auto top = read_i32(packet, 12);
    require(width >= 1 && width <= 128 && height >= 1 && height <= 128,
            "frame extent out of range " + name);
    const auto cells = width * height;
    require(packet.size() == 16 + cells * 2, "EDL1 length mismatch in frame " + name);

    Bytes expected(cells);
    std::uint64_t local_hidden = 0;
    std::uint64_t local_revealed = 0;
    std::uint64_t local_drawable = 0;
    for (std::size_t i = 0; i < cells; ++i) {
        const auto tile = packet[16 + 2 * i];
        const auto ore = packet[16 + 2 * i + 1];
        expected[i] = reference_material(tile, ore);
        if (expected[i] != 0) ++local_drawable;
        if (tile == 4 && ore == 0) {
            ++local_hidden;
            require(expected[i] == 3, "independent hidden-Lumen oracle is inconsistent");
        }
        if (tile == 4 && ore != 0) ++local_revealed;
    }
    hidden_lumen += local_hidden;
    revealed_lumen += local_revealed;
    if (name == "wide_dense") {
        require(width == 128 && height == 128 && local_drawable > cells / 2,
                "wide_dense is not a dense 128x128 terrain frame");
        wide_dense_cells = local_drawable;
    }

    Bytes output(EIDOLITH_FRAME_V1_MAX_OUTPUT);
    const auto written = eidolith_frame_v1(packet.data(), packet.size(), output.data(), output.size());
    require(written >= EIDOLITH_FRAME_V1_HEADER_SIZE,
            "Rust frame ABI rejected replay frame " + name + " status=" + std::to_string(written));
    const auto length = static_cast<std::size_t>(written);
    output.resize(length);
    require(output[0] == 'E' && output[1] == 'D' && output[2] == 'F' && output[3] == '1',
            "Rust frame ABI returned bad EDF1 magic in " + name);
    require(read_u16(output, 4) == width && read_u16(output, 6) == height &&
                read_i32(output, 8) == left && read_i32(output, 12) == top,
            "Rust frame ABI changed viewport metadata in " + name);
    const auto dense_count = read_u16(output, 16);
    const auto draw_count = read_u16(output, 18);
    require(dense_count == cells, "Rust frame ABI dense count mismatch in " + name);
    const auto material_offset = static_cast<std::size_t>(EIDOLITH_FRAME_V1_HEADER_SIZE);
    require(material_offset + cells <= output.size(), "short EDF1 dense map in " + name);

    for (std::size_t i = 0; i < cells; ++i) {
        const auto actual = output[material_offset + i];
        if (actual != expected[i]) {
            const auto x = left + static_cast<std::int32_t>(i % width);
            const auto y = top + static_cast<std::int32_t>(i / width);
            material_mismatch(name, x, y, expected[i], actual);
        }
    }

    std::array<std::uint16_t, 7> offsets{};
    for (std::size_t i = 0; i < offsets.size(); ++i) offsets[i] = read_u16(output, 20 + 2 * i);
    std::uint16_t expected_draws = 0;
    for (std::uint8_t material = 1; material <= 6; ++material) {
        const auto batch_index = static_cast<std::size_t>(material - 1);
        require(offsets[batch_index] == expected_draws,
                "EDF1 batch offsets are not contiguous in " + name);
        for (std::size_t i = 0; i < cells; ++i) {
            if (expected[i] == material) ++expected_draws;
        }
        require(offsets[batch_index + 1] == expected_draws,
                "EDF1 batch count differs from reference in " + name);
    }
    require(draw_count == expected_draws && offsets[0] == 0 && offsets[6] == draw_count,
            "EDF1 draw count/terminal offset mismatch in " + name);
    const auto index_offset = material_offset + cells;
    require(index_offset + static_cast<std::size_t>(draw_count) * 2 == output.size(),
            "EDF1 byte length mismatch in " + name);
    std::size_t cursor = 0;
    for (std::uint8_t material = 1; material <= 6; ++material) {
        for (std::size_t i = 0; i < cells; ++i) {
            if (expected[i] != material) continue;
            const auto local_index = read_u16(output, index_offset + cursor * 2);
            if (local_index != i) {
                const auto actual_material = local_index < cells ? expected[local_index] : 0;
                const auto x = left + static_cast<std::int32_t>(i % width);
                const auto y = top + static_cast<std::int32_t>(i / width);
                material_mismatch(name, x, y, material, actual_material);
            }
            ++cursor;
        }
    }
    check_chunk_copy(name, packet, output, width, height, material_offset, chunks);
}

} // namespace

int main(int argc, char** argv) try {
    require(argc == 2, "usage: eidolith_replay_lab <frame-fixture-directory>");
    const std::filesystem::path directory(argv[1]);
    const auto names = frame_names(directory);
    std::uint64_t chunk_plans = 0;
    std::uint64_t hidden_lumen = 0;
    std::uint64_t revealed_lumen = 0;
    std::uint64_t wide_dense_cells = 0;
    for (const auto& name : names) {
        replay_frame(name, directory, chunk_plans, hidden_lumen, revealed_lumen,
                     wide_dense_cells);
    }
    require(hidden_lumen > 0 && revealed_lumen > 0,
            "replay did not contain both concealed and revealed Lumen");
    const auto hidden_frame = std::find(names.begin(), names.end(), "ore_hidden");
    const auto reveal_frame = std::find(names.begin(), names.end(), "ore_revealed");
    require(hidden_frame != names.end() && reveal_frame != names.end(),
            "replay lacks named hidden/revealed Lumen witnesses");
    require(wide_dense_cells > 0, "replay lacks the wide_dense witness");
    std::printf(
        "EIDOLITH_REPLAY_LAB_CPP_ABI_PASS backend=CPU_HOST frames=%zu material_oracle=independent hidden_lumen_cells=%llu revealed_lumen_cells=%llu wide_dense_nonair_cells=%llu cpp_chunk_copy_plans=%llu software_vulkan=not_run real_gpu=not_measured fold_fps=not_measured\n",
        names.size(), static_cast<unsigned long long>(hidden_lumen),
        static_cast<unsigned long long>(revealed_lumen),
        static_cast<unsigned long long>(wide_dense_cells),
        static_cast<unsigned long long>(chunk_plans));
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "EIDOLITH_REPLAY_LAB_CPP_FAIL: %s\n", error.what());
    return 1;
}
