#pragma once
#include "common/image.h"
#include "gpu_types.h"
#include "types.h"
#include <atomic>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <unordered_map>
#include <unordered_set>
#include <vector>

/* Replacement pictures for 4 and 8-bit textures.
 *
 * A game copies its pictures into video memory and draws polygons that read them through a palette. Video memory
 * alone does not say where one picture ends, so every copy into it is remembered here as an Upload, which owns its
 * texels until something else is put over them. What a primitive reads is then a list of uploads, and each one's
 * part of the 256x256 texture page, with its palette, names a file:
 *   tex<4|8>-<data hash>-<palette hash>-<width>x<height>.png
 * The data hash is XXH3-64 of the part's halfwords, row by row; the palette hash is XXH3-64 of the palette entries
 * from the lowest to the highest index the part uses.
 *
 * Packs made for DuckStation work too. Their files are named after the whole upload and say which part they show:
 *   texupload-<P4|P8>-<data hash>-<palette hash>-<upload size>-<x>-<y>-<part size>-P<lowest>-<highest>.png
 * "STP4" and "STP8" are for pictures that were drawn see-through. */

/* One replacement file. The decoded texels live here only until the renderer has taken them. */
struct HDTexture
{
  enum State : uint32_t
  {
    Idle,   /* not in memory */
    Queued, /* being read */
    Ready,  /* its texels wait here for the renderer to take: see TakeReady() */
    OnGPU,
    Failed
  };

  std::string filename;
  /* Half see-through means that the game may blend the texel, not that the picture is thin there. */
  bool half_alpha = false;
  std::atomic<uint32_t> state{Idle};
  uint32_t width = 0;
  uint32_t height = 0;
  uint32_t levels = 0;
  /* Every mip level, largest first; the colours are multiplied by the alpha. */
  std::vector<uint32_t> pixels;
};

class HDTextures
{
public:
  static constexpr uint32_t MAX_REGIONS = 8;

  /* A part of the texture page. Without a texture it is one that keeps the game's own picture, over a part with. */
  struct Region
  {
    HDTexture* texture;
    uint32_t rect;    /* x | y << 8 | (width - 1) << 16 | (height - 1) << 24, in texels of the page */
    /* Where in the picture the part starts, and the size of that: an upload can be larger than a page. */
    uint16_t first_row, rows, first_column, columns;
    uint32_t flagged; /* the palette marks colours as see-through ones */
    uint32_t unused;
  };

  /* What one primitive reads: where parts overlap, the first one wins. */
  struct Draw
  {
    uint32_t count = 0;
    Region regions[MAX_REGIONS] = {};

    bool operator==(const Draw& rhs) const
    {
      return count == rhs.count && std::memcmp(regions, rhs.regions, sizeof(Region) * count) == 0;
    }
    bool operator!=(const Draw& rhs) const { return !(*this == rhs); }
  };

  /* A picture for a part of an upload, from a pack made for DuckStation. The part is in texels of the upload. */
  struct Part
  {
    HDTexture* texture;
    uint64_t palette;
    uint16_t x, y, width, height;
    uint8_t low, high;
  };

  HDTextures();
  ~HDTextures();

  /* The files of the running game. The renderer has to let go of the old ones first: see GetGeneration(). */
  void Clear();
  bool Add(const std::string& filename);
  /* Lets a DuckStation pack use one picture for another name. */
  bool AddAlias(const std::string& title, const std::string& filename);
  size_t GetCount() const { return m_files.size() + m_num_parts; }
  /* Changes whenever the HDTextures handed out before are gone. */
  uint32_t GetGeneration() const { return m_generation; }

  /* Starts reading a file, on another thread. */
  void Request(HDTexture* texture);
  /* The next texture that finished loading, or null. */
  HDTexture* TakeReady();

  /* The file for a picture and palette, or null. */
  HDTexture* Lookup(uint32_t depth, uint64_t data, uint64_t palette, uint32_t width, uint32_t height) const;
  /* Whether there is a file for the picture with any palette. */
  bool HasData(uint32_t depth, uint64_t data, uint32_t width, uint32_t height) const;
  /* The pictures for parts of an upload, with any palette, or null. The size is in halfwords. */
  bool HasParts() const { return m_num_parts != 0; }
  const std::vector<Part>* GetParts(uint32_t depth, uint64_t data, uint32_t width, uint32_t height) const;

private:
  struct Key
  {
    uint64_t data, palette;
    bool operator==(const Key& rhs) const { return data == rhs.data && palette == rhs.palette; }
  };
  struct KeyHash
  {
    size_t operator()(const Key& k) const
    {
      return static_cast<size_t>(k.data ^ (k.palette * UINT64_C(0x9E3779B97F4A7C15)));
    }
  };

  static uint64_t FileData(uint32_t depth, uint64_t data, uint32_t width, uint32_t height);
  static bool Load(HDTexture* texture);
  bool AddPart(const char* title, const std::string& filename);
  void LoaderThread();
  void StopLoader();

  std::unordered_map<Key, std::unique_ptr<HDTexture>, KeyHash> m_files;
  std::unordered_set<uint64_t> m_data;
  std::unordered_map<uint64_t, std::vector<Part>> m_parts;
  std::unordered_map<std::string, std::unique_ptr<HDTexture>> m_part_files;
  size_t m_num_parts = 0;
  uint32_t m_generation = 0;

  std::thread m_thread;
  std::mutex m_lock;
  std::condition_variable m_wake;
  std::deque<HDTexture*> m_queue;
  std::deque<HDTexture*> m_ready;
  bool m_stopping = false;

};

/* Remembers what was copied into video memory. */
class VRAMTracker
{
public:
  struct Rect
  {
    uint16_t x, y, width, height;
  };

  VRAMTracker();
  ~VRAMTracker();

  void Reset();

  void OnUpload(uint32_t x, uint32_t y, uint32_t width, uint32_t height, const uint16_t* data, bool set_mask,
                bool check_mask);
  void OnFill(uint32_t x, uint32_t y, uint32_t width, uint32_t height, uint32_t color);
  void OnCopy(uint32_t src_x, uint32_t src_y, uint32_t dst_x, uint32_t dst_y, uint32_t width, uint32_t height,
              bool set_mask, bool check_mask);
  /* Something was drawn in here (right and bottom not included). */
  ALWAYS_INLINE void OnDrawn(uint32_t left, uint32_t top, uint32_t right, uint32_t bottom)
  {
    if (left < right && top < bottom && AnyOwned(left, top, right, bottom))
      DrawnOver(left, top, right, bottom);
  }
  /* All of video memory was replaced: keeps the uploads that are still there. */
  void OnReplaced(const uint16_t* data);

  /* The game's own texels, where they are known, over what the GPU says is in video memory. */
  void PatchReadback(uint16_t* vram, uint32_t x, uint32_t y, uint32_t width, uint32_t height) const;

  /* The uploads nothing was put over. */
  std::vector<Rect> GetIntactUploads() const;

  /* All that is known but the texels, which a save state has anyway: call OnReplaced() with those before SetState().
   * False, with nothing known, when the data makes no sense. */
  std::vector<uint8_t> GetState() const;
  bool SetState(const uint8_t* data, size_t size);
  const uint16_t* GetTexels() const { return m_texels.data(); }

  /* What a primitive reads, or null when nothing of it is replaced. The coordinates are inclusive. */
  const HDTextures::Draw* Find(HDTextures& textures, uint32_t mode, uint32_t palette, uint32_t window_and_x,
                               uint32_t window_and_y, uint32_t window_or_x, uint32_t window_or_y, uint32_t min_u,
                               uint32_t min_v, uint32_t max_u, uint32_t max_v);
  void Forget() { m_change++; }

private:
  static constexpr uint32_t MAX_UPLOADS = 4096;
  static constexpr uint32_t NOBODY = 0;
  static constexpr uint32_t CELL_SHIFT = 4;
  static constexpr uint32_t CELLS_X = VRAM_WIDTH >> CELL_SHIFT;
  static constexpr uint32_t CELLS_Y = VRAM_HEIGHT >> CELL_SHIFT;
  static constexpr uint32_t MEMO_SIZE = 2048;
  /* Of texels in a save state, which has a fixed size. */
  static constexpr size_t MAX_SAVED_DATA = 2 * 1024 * 1024;

  /* An upload read through one texture page: its columns [x0, x1). */
  struct View
  {
    uint16_t x0, x1;
    uint8_t depth, low, high; /* the lowest and highest index used */
    bool replaced;            /* there is a file for some palette */
    uint32_t generation;      /* of the files that was looked up in */
    uint64_t hash;
  };

  struct Upload
  {
    std::vector<uint16_t> data; /* empty when the slot is free */
    std::vector<View> views;
    uint16_t x = 0, y = 0, width = 0, height = 0;
    uint32_t owned = 0; /* texels still showing it */
    bool hashed = false;
    uint64_t hash = 0; /* of all of it, once hashed */
    uint32_t order = 0;
  };

  /* An upload in a save state. The texels of one that was partly overwritten follow, as they are nowhere else. */
  struct SavedUpload
  {
    uint16_t x, y, width, height, slot, has_data;
  };

  /* The owner of texels next to each other, in a save state. */
  struct SavedRun
  {
    uint32_t slot, count;
  };

  struct Memo
  {
    uint64_t key = 0;
    uint32_t change = 0;
    HDTextures::Draw draw;
  };

  bool AnyOwned(uint32_t left, uint32_t top, uint32_t right, uint32_t bottom) const
  {
    const uint32_t first = left >> CELL_SHIFT, last = (right - 1) >> CELL_SHIFT;
    const uint64_t mask = ((last - first) == 63) ? ~UINT64_C(0) : (((UINT64_C(1) << (last - first + 1)) - 1) << first);
    for (uint32_t row = top >> CELL_SHIFT; row <= (bottom - 1) >> CELL_SHIFT; row++)
    {
      if (m_owned_cells[row] & mask)
        return true;
    }
    return false;
  }

  void DrawnOver(uint32_t left, uint32_t top, uint32_t right, uint32_t bottom);
  void Own(uint32_t x, uint32_t y, uint32_t width, uint32_t height, uint32_t slot);
  void Drop(uint32_t slot);
  /* The rectangle now holds one picture, already in m_texels. */
  void AddUpload(uint32_t x, uint32_t y, uint32_t width, uint32_t height);
  const View& GetView(Upload& upload, uint32_t x0, uint32_t x1, uint32_t depth, const HDTextures& textures);

  std::vector<uint16_t> m_texels;
  std::vector<uint16_t> m_owner;
  std::vector<Upload> m_uploads;
  std::vector<uint16_t> m_free;
  std::vector<uint16_t> m_scratch;
  std::vector<Memo> m_memo;
  uint64_t m_owned_cells[CELLS_Y] = {};
  uint16_t m_cell_count[CELLS_Y][CELLS_X] = {};
  uint32_t m_order = 0;
  uint32_t m_change = 1;
};
