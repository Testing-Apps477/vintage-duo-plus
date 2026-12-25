#pragma once
#include "common/hash_combine.h"
#include "common/image.h"
#include "hd_textures.h"
#include "types.h"
#include <string>
#include <unordered_map>
#include <vector>

struct TextureReplacementHash
{
  uint64_t low;
  uint64_t high;

  std::string ToString() const;
  bool ParseString(const std::string_view& sv);

  bool operator==(const TextureReplacementHash& rhs) const { return low == rhs.low && high == rhs.high; }
};

namespace std {
template<>
struct hash<TextureReplacementHash>
{
  size_t operator()(const TextureReplacementHash& h) const
  {
    size_t hash_hash = std::hash<uint64_t>{}(h.low);
    hash_combine(hash_hash, h.high);
    return hash_hash;
  }
};
} // namespace std

using TextureReplacementTexture = Common::RGBA8Image;

class TextureReplacements
{
public:
  enum class ReplacmentType
  {
    VRAMWrite
  };

  TextureReplacements();
  ~TextureReplacements();

  void SetGameID(const std::string& game_id);

  void Reload();

  const TextureReplacementTexture* GetVRAMWriteReplacement(uint32_t width, uint32_t height, const void* pixels);

  bool HasVRAMWriteReplacements() const { return !m_vram_write_replacements.empty(); }

  /* The 4 and 8-bit textures (hd_textures.h). */
  HDTextures& GetHDTextures() { return m_hd_textures; }

  /* Where the running game's files are, instead of the folder in the system directory. Empty: that one. */
  void SetSourceDirectory(const std::string& dir)
  {
    m_source_directory = dir;
    m_source_directory_changed = true;
  }

  void Shutdown();

private:
  // A replacement found on disk: its file, and its texels once a VRAM
  // write has asked for them. A file that did not decode is not read again.
  struct VRAMWriteReplacement
  {
    std::string filename;
    TextureReplacementTexture texture;
    bool load_failed = false;
  };

  using VRAMWriteReplacementMap = std::unordered_map<TextureReplacementHash, VRAMWriteReplacement>;

  static bool ParseReplacementFilename(const std::string& filename, TextureReplacementHash* replacement_hash,
                                       ReplacmentType* replacement_type);

  std::string GetSourceDirectory() const;

  TextureReplacementHash GetVRAMWriteHash(uint32_t width, uint32_t height, const void* pixels) const;

  void FindTextures(const std::string& dir);
  void ReadAliases(const std::string& config, const std::vector<std::string>& filenames);

  const TextureReplacementTexture* LoadTexture(VRAMWriteReplacement& replacement);
  void PreloadTextures();

  std::string m_game_id;
  std::string m_source_directory;
  bool m_source_directory_changed = false;
  HDTextures m_hd_textures;

  VRAMWriteReplacementMap m_vram_write_replacements;
};

extern TextureReplacements g_texture_replacements;