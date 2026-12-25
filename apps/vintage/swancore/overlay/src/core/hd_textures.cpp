#include "hd_textures.h"
#include "common/log.h"
#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <encodings/xxh3.h>
Log_SetChannel(HDTextures);

/* ---- the files ---- */

HDTextures::HDTextures() = default;

HDTextures::~HDTextures()
{
  StopLoader();
}

void HDTextures::Clear()
{
  StopLoader();
  m_files.clear();
  m_data.clear();
  m_parts.clear();
  m_part_files.clear();
  m_num_parts = 0;
  m_ready.clear();
  m_generation++;
}

uint64_t HDTextures::FileData(uint32_t depth, uint64_t data, uint32_t width, uint32_t height)
{
  /* The hash alone does not tell the same halfwords read as 4-bit from 8-bit, or 16x4 from 8x8. */
  return data ^ ((static_cast<uint64_t>(width) << 20 | height << 4 | (depth + 1)) * UINT64_C(0xD6E8FEB86659FD93));
}

static bool IsPicture(const char* extension)
{
  char lower[8] = {};
  for (size_t i = 0; i < sizeof(lower) - 1 && extension[i]; i++)
    lower[i] = extension[i] | 0x20;
  for (const char* known : {"png", "jpg", "jpeg", "tga", "bmp"})
  {
    if (std::strcmp(lower, known) == 0)
      return true;
  }
  return false;
}

bool HDTextures::AddPart(const char* title, const std::string& filename)
{
  const bool half_alpha = std::strncmp(title, "texupload-ST", 12) == 0;
  unsigned bits, upload_width, upload_height, x, y, width, height, low, high;
  unsigned long long data, palette;
  if (std::sscanf(title + (half_alpha ? 12 : 10), "P%1u-%16llx-%16llx-%4ux%4u-%4u-%4u-%4ux%4u-P%3u-%3u", &bits, &data,
                  &palette, &upload_width, &upload_height, &x, &y, &width, &height, &low, &high) != 11 ||
      (bits != 4 && bits != 8) || upload_width == 0 || upload_width > VRAM_WIDTH || upload_height == 0 ||
      upload_height > VRAM_HEIGHT || width == 0 || x + width > upload_width * (16 / bits) || height == 0 ||
      y + height > upload_height || low > high || high >= (1u << bits))
    return false;

  std::vector<Part>& parts = m_parts[FileData(bits == 8 ? 1 : 0, data, upload_width, upload_height)];
  const Part part = {nullptr,
                     palette,
                     static_cast<uint16_t>(x),
                     static_cast<uint16_t>(y),
                     static_cast<uint16_t>(width),
                     static_cast<uint16_t>(height),
                     static_cast<uint8_t>(low),
                     static_cast<uint8_t>(high)};
  /* A picture can be there both for see-through use and for the rest, with the same colours. */
  for (const Part& p : parts)
  {
    if (p.palette == part.palette && p.x == part.x && p.y == part.y && p.width == part.width &&
        p.height == part.height && p.low == part.low && p.high == part.high)
      return true;
  }

  std::unique_ptr<HDTexture>& texture = m_part_files[filename];
  if (!texture)
  {
    texture = std::make_unique<HDTexture>();
    texture->filename = filename;
    texture->half_alpha = half_alpha;
  }
  parts.push_back(part);
  parts.back().texture = texture.get();
  m_num_parts++;
  return true;
}

bool HDTextures::AddAlias(const std::string& title, const std::string& filename)
{
  return std::strncmp(title.c_str(), "texupload-", 10) == 0 && AddPart(title.c_str(), filename);
}

const std::vector<HDTextures::Part>* HDTextures::GetParts(uint32_t depth, uint64_t data, uint32_t width,
                                                          uint32_t height) const
{
  const auto it = m_parts.find(FileData(depth, data, width, height));
  return it != m_parts.end() ? &it->second : nullptr;
}

bool HDTextures::Add(const std::string& filename)
{
  const size_t slash = filename.find_last_of("/\\");
  const char* title = filename.c_str() + (slash == std::string::npos ? 0 : slash + 1);
  if (std::strncmp(title, "texupload-", 10) == 0)
  {
    const char* dot = std::strrchr(title, '.');
    return dot && IsPicture(dot + 1) && AddPart(title, filename);
  }

  unsigned bits, width, height;
  unsigned long long data, palette;
  char extension[8];
  int end = 0;
  if (std::sscanf(title, "tex%1u-%16llx-%16llx-%ux%u.%7[a-zA-Z]%n", &bits, &data, &palette, &width, &height, extension,
                  &end) != 6 ||
      title[end] != '\0' || (bits != 4 && bits != 8) || width == 0 || width > 256 || height == 0 ||
      height > VRAM_HEIGHT)
    return false;
  if (!IsPicture(extension))
    return false;

  const uint64_t file_data = FileData(bits == 8 ? 1 : 0, data, width, height);
  std::unique_ptr<HDTexture>& texture = m_files[Key{file_data, palette}];
  if (texture)
  {
    Log_WarningPrintf("Duplicate texture replacement: '%s' and '%s'", texture->filename.c_str(), filename.c_str());
    return false;
  }
  texture = std::make_unique<HDTexture>();
  texture->filename = filename;
  m_data.insert(file_data);
  return true;
}

HDTexture* HDTextures::Lookup(uint32_t depth, uint64_t data, uint64_t palette, uint32_t width, uint32_t height) const
{
  const auto it = m_files.find(Key{FileData(depth, data, width, height), palette});
  return it != m_files.end() ? it->second.get() : nullptr;
}

bool HDTextures::HasData(uint32_t depth, uint64_t data, uint32_t width, uint32_t height) const
{
  return m_data.find(FileData(depth, data, width, height)) != m_data.end();
}

void HDTextures::Request(HDTexture* texture)
{
  texture->state = HDTexture::Queued;
  {
    std::lock_guard<std::mutex> guard(m_lock);
    m_queue.push_back(texture);
  }
  if (!m_thread.joinable())
    m_thread = std::thread(&HDTextures::LoaderThread, this);
  m_wake.notify_one();
}

void HDTextures::StopLoader()
{
  if (!m_thread.joinable())
    return;
  {
    std::lock_guard<std::mutex> guard(m_lock);
    m_queue.clear();
    m_stopping = true;
  }
  m_wake.notify_one();
  m_thread.join();
  m_stopping = false;
}

void HDTextures::LoaderThread()
{
  std::unique_lock<std::mutex> guard(m_lock);
  for (;;)
  {
    m_wake.wait(guard, [this]() { return m_stopping || !m_queue.empty(); });
    if (m_stopping)
      return;
    HDTexture* texture = m_queue.front();
    m_queue.pop_front();
    guard.unlock();
    const bool loaded = Load(texture);
    if (!loaded)
      Log_ErrorPrintf("Failed to load '%s'", texture->filename.c_str());
    texture->state = loaded ? HDTexture::Ready : HDTexture::Failed;
    guard.lock();
    if (loaded)
      m_ready.push_back(texture);
  }
}

HDTexture* HDTextures::TakeReady()
{
  std::lock_guard<std::mutex> guard(m_lock);
  if (m_ready.empty())
    return nullptr;
  HDTexture* texture = m_ready.front();
  m_ready.pop_front();
  return texture;
}

/* Half the size, each texel the average of four. */
static void Halve(const uint32_t* in, uint32_t in_width, uint32_t* out, uint32_t width, uint32_t height)
{
  for (uint32_t y = 0; y < height; y++)
  {
    const uint32_t* row = in + static_cast<size_t>(y) * 2 * in_width;
    for (uint32_t x = 0; x < width; x++, row += 2)
    {
      const uint32_t p[4] = {row[0], row[1], row[in_width], row[in_width + 1]};
      uint32_t even = 0x00020002u, odd = 0x00020002u;
      for (const uint32_t c : p)
      {
        even += c & 0x00FF00FFu;
        odd += (c >> 8) & 0x00FF00FFu;
      }
      *out++ = ((even >> 2) & 0x00FF00FFu) | ((odd >> 2) & 0x00FF00FFu) << 8;
    }
  }
}

bool HDTextures::Load(HDTexture* texture)
{
  /* What every GPU can do. Larger ones are made smaller. */
  static constexpr uint32_t MAX_SIZE = 4096;

  Common::RGBA8Image image;
  if (!Common::LoadImageFromFile(&image, texture->filename.c_str()) || !image.IsValid())
    return false;

  uint32_t width = image.GetWidth(), height = image.GetHeight();
  /* The image owns what it decoded, so it can be changed in place. */
  uint32_t* const pixels = const_cast<uint32_t*>(image.GetPixels());
  for (size_t i = 0; i < static_cast<size_t>(width) * height; i++)
  {
    uint32_t c = pixels[i];
    if (texture->half_alpha)
      c = (c & 0x00FFFFFFu) | std::min<uint32_t>((c >> 24) * 2, 255) << 24;
    const uint32_t a = c >> 24;
    pixels[i] = (a == 255) ? c :
                             (a << 24 | ((c >> 16 & 255) * a + 127) / 255 << 16 | ((c >> 8 & 255) * a + 127) / 255 << 8 |
                              ((c & 255) * a + 127) / 255);
  }
  while (width > MAX_SIZE || height > MAX_SIZE)
  {
    if (width < 2 || height < 2)
      return false;
    /* Writes stay behind what is still to be read. */
    Halve(pixels, width, pixels, width / 2, height / 2);
    width /= 2;
    height /= 2;
  }

  uint32_t levels = 1;
  size_t total = static_cast<size_t>(width) * height;
  for (uint32_t w = width, h = height; levels < 5 && w > 1 && h > 1; levels++)
  {
    w /= 2;
    h /= 2;
    total += static_cast<size_t>(w) * h;
  }
  texture->pixels.resize(total);
  texture->width = width;
  texture->height = height;
  texture->levels = levels;

  uint32_t* out = texture->pixels.data();
  std::memcpy(out, pixels, static_cast<size_t>(width) * height * sizeof(uint32_t));
  for (uint32_t level = 1; level < levels; level++)
  {
    const uint32_t* above = out;
    out += static_cast<size_t>(width) * height;
    Halve(above, width, out, width / 2, height / 2);
    width /= 2;
    height /= 2;
  }
  return true;
}

/* ---- what is in video memory ---- */

VRAMTracker::VRAMTracker() : m_memo(MEMO_SIZE)
{
  Reset();
}

VRAMTracker::~VRAMTracker() = default;

void VRAMTracker::Reset()
{
  m_texels.assign(VRAM_WIDTH * VRAM_HEIGHT, 0);
  m_owner.assign(VRAM_WIDTH * VRAM_HEIGHT, NOBODY);
  m_uploads.clear();
  m_uploads.resize(MAX_UPLOADS);
  m_free.clear();
  for (uint32_t slot = MAX_UPLOADS - 1; slot > NOBODY; slot--)
    m_free.push_back(static_cast<uint16_t>(slot));
  std::memset(m_owned_cells, 0, sizeof(m_owned_cells));
  std::memset(m_cell_count, 0, sizeof(m_cell_count));
  m_change++;
}

void VRAMTracker::Drop(uint32_t slot)
{
  Upload& upload = m_uploads[slot];
  /* The memory goes too: thousands of slots would otherwise keep the largest they ever held. */
  std::vector<uint16_t>().swap(upload.data);
  upload.views.clear();
  upload.owned = 0;
  m_free.push_back(static_cast<uint16_t>(slot));
}

/* Takes the rectangle from whoever had it. */
void VRAMTracker::Own(uint32_t x, uint32_t y, uint32_t width, uint32_t height, uint32_t slot)
{
  for (uint32_t row = y; row < y + height; row++)
  {
    const uint32_t cell_y = row >> CELL_SHIFT;
    for (uint32_t col = x; col < x + width;)
    {
      const uint32_t cell_x = col >> CELL_SHIFT;
      const uint32_t end = std::min((cell_x + 1) << CELL_SHIFT, x + width);
      uint16_t& count = m_cell_count[cell_y][cell_x];
      uint16_t* owner = &m_owner[row * VRAM_WIDTH + col];
      if (count != 0)
      {
        for (uint32_t i = 0; i < end - col; i++)
        {
          const uint32_t old = owner[i];
          if (old == NOBODY)
            continue;
          count--;
          if (--m_uploads[old].owned == 0)
            Drop(old);
        }
      }
      std::fill_n(owner, end - col, static_cast<uint16_t>(slot));
      if (slot != NOBODY)
        count += static_cast<uint16_t>(end - col);
      if (count != 0)
        m_owned_cells[cell_y] |= UINT64_C(1) << cell_x;
      else
        m_owned_cells[cell_y] &= ~(UINT64_C(1) << cell_x);
      col = end;
    }
  }
  m_change++;
}

void VRAMTracker::DrawnOver(uint32_t left, uint32_t top, uint32_t right, uint32_t bottom)
{
  for (uint32_t y = top; y < bottom; y++)
  {
    const uint16_t* owner = &m_owner[y * VRAM_WIDTH];
    for (uint32_t x = left; x < right; x++)
    {
      if (owner[x] != NOBODY)
      {
        Own(left, y, right - left, bottom - y, NOBODY);
        return;
      }
    }
  }
}

void VRAMTracker::AddUpload(uint32_t x, uint32_t y, uint32_t width, uint32_t height)
{
  /* Single rows are palettes. */
  if (height < 2 || m_free.empty())
  {
    Own(x, y, width, height, NOBODY);
    return;
  }
  /* The slot is taken before Own() can hand back others. */
  const uint32_t slot = m_free.back();
  m_free.pop_back();
  Upload& upload = m_uploads[slot];
  upload.data.resize(static_cast<size_t>(width) * height);
  for (uint32_t row = 0; row < height; row++)
    std::memcpy(&upload.data[static_cast<size_t>(row) * width], &m_texels[(y + row) * VRAM_WIDTH + x], width * 2);
  upload.x = static_cast<uint16_t>(x);
  upload.y = static_cast<uint16_t>(y);
  upload.width = static_cast<uint16_t>(width);
  upload.height = static_cast<uint16_t>(height);
  upload.owned = width * height;
  upload.hashed = false;
  upload.order = ++m_order;
  Own(x, y, width, height, slot);
}

/* Calls f(x, y, width, height, column, row) for each piece of a rectangle that may run over the edges. */
template<typename F>
static void ForEachPiece(uint32_t x, uint32_t y, uint32_t width, uint32_t height, const F& f)
{
  for (uint32_t row = 0; row < height;)
  {
    const uint32_t py = (y + row) % VRAM_HEIGHT, ph = std::min(height - row, VRAM_HEIGHT - py);
    for (uint32_t col = 0; col < width;)
    {
      const uint32_t px = (x + col) % VRAM_WIDTH, pw = std::min(width - col, VRAM_WIDTH - px);
      f(px, py, pw, ph, col, row);
      col += pw;
    }
    row += ph;
  }
}

void VRAMTracker::OnUpload(uint32_t x, uint32_t y, uint32_t width, uint32_t height, const uint16_t* data, bool set_mask,
                           bool check_mask)
{
  const uint16_t mask_or = set_mask ? 0x8000 : 0;
  ForEachPiece(x, y, width, height, [&](uint32_t px, uint32_t py, uint32_t pw, uint32_t ph, uint32_t col, uint32_t row) {
    for (uint32_t j = 0; j < ph; j++)
    {
      const uint16_t* in = data + static_cast<size_t>(row + j) * width + col;
      uint16_t* out = &m_texels[(py + j) * VRAM_WIDTH + px];
      if (!check_mask && !mask_or)
      {
        std::memcpy(out, in, pw * 2);
        continue;
      }
      for (uint32_t i = 0; i < pw; i++)
      {
        if (!check_mask || !(out[i] & 0x8000))
          out[i] = in[i] | mask_or;
      }
    }
    /* A picture that runs over the edge of video memory is not one the dump makes. One that leaves out masked texels
     * depends on what was drawn there, which is not known here. */
    if (pw == width && ph == height && !check_mask)
      AddUpload(px, py, pw, ph);
    else
      Own(px, py, pw, ph, NOBODY);
  });
}

void VRAMTracker::OnFill(uint32_t x, uint32_t y, uint32_t width, uint32_t height, uint32_t color)
{
  const uint16_t value =
    static_cast<uint16_t>((color >> 3 & 31) | (color >> 11 & 31) << 5 | (color >> 19 & 31) << 10);
  ForEachPiece(x, y, width, height, [&](uint32_t px, uint32_t py, uint32_t pw, uint32_t ph, uint32_t, uint32_t) {
    for (uint32_t j = 0; j < ph; j++)
      std::fill_n(&m_texels[(py + j) * VRAM_WIDTH + px], pw, value);
    if (AnyOwned(px, py, px + pw, py + ph))
      Own(px, py, pw, ph, NOBODY);
    else
      m_change++;
  });
}

void VRAMTracker::OnCopy(uint32_t src_x, uint32_t src_y, uint32_t dst_x, uint32_t dst_y, uint32_t width, uint32_t height,
                         bool set_mask, bool check_mask)
{
  /* Only what came from uploads is known: a copy of something drawn (the last frame, say) is nobody's. */
  bool known = true;
  m_scratch.resize(static_cast<size_t>(width) * height);
  ForEachPiece(src_x, src_y, width, height,
               [&](uint32_t px, uint32_t py, uint32_t pw, uint32_t ph, uint32_t col, uint32_t row) {
                 for (uint32_t j = 0; j < ph; j++)
                 {
                   const uint16_t* owner = &m_owner[(py + j) * VRAM_WIDTH + px];
                   for (uint32_t i = 0; known && i < pw; i++)
                     known = owner[i] != NOBODY;
                   std::memcpy(&m_scratch[static_cast<size_t>(row + j) * width + col],
                               &m_texels[(py + j) * VRAM_WIDTH + px], pw * 2);
                 }
               });
  if (known)
  {
    const std::vector<uint16_t> data(std::move(m_scratch));
    OnUpload(dst_x, dst_y, width, height, data.data(), set_mask, check_mask);
    return;
  }
  ForEachPiece(dst_x, dst_y, width, height,
               [&](uint32_t px, uint32_t py, uint32_t pw, uint32_t ph, uint32_t col, uint32_t row) {
                 for (uint32_t j = 0; j < ph; j++)
                   std::memcpy(&m_texels[(py + j) * VRAM_WIDTH + px],
                               &m_scratch[static_cast<size_t>(row + j) * width + col], pw * 2);
                 Own(px, py, pw, ph, NOBODY);
               });
}

void VRAMTracker::OnReplaced(const uint16_t* data)
{
  std::memcpy(m_texels.data(), data, VRAM_WIDTH * VRAM_HEIGHT * 2);
  for (uint32_t slot = NOBODY + 1; slot < MAX_UPLOADS; slot++)
  {
    const Upload& upload = m_uploads[slot];
    if (upload.data.empty())
      continue;
    bool same = true;
    for (uint32_t row = 0; row < upload.height && same; row++)
    {
      const uint32_t offset = (upload.y + row) * VRAM_WIDTH + upload.x;
      const uint16_t* was = &upload.data[static_cast<size_t>(row) * upload.width];
      if (std::memcmp(&m_texels[offset], was, upload.width * 2) == 0)
        continue;
      for (uint32_t i = 0; i < upload.width && same; i++)
        same = m_owner[offset + i] != slot || m_texels[offset + i] == was[i];
    }
    if (same)
      continue;
    const uint32_t x = upload.x, y = upload.y, width = upload.width, height = upload.height;
    for (uint32_t row = y; row < y + height; row++)
    {
      for (uint32_t col = x; col < x + width; col++)
      {
        if (m_owner[row * VRAM_WIDTH + col] == slot)
          Own(col, row, 1, 1, NOBODY);
      }
    }
  }
  m_change++;
}

void VRAMTracker::PatchReadback(uint16_t* vram, uint32_t x, uint32_t y, uint32_t width, uint32_t height) const
{
  for (uint32_t row = y; row < y + height; row++)
  {
    if (!m_owned_cells[row >> CELL_SHIFT])
      continue;
    const uint32_t offset = row * VRAM_WIDTH;
    for (uint32_t col = x; col < x + width; col++)
    {
      if (m_owner[offset + col] != NOBODY)
        vram[offset + col] = m_texels[offset + col];
    }
  }
}

std::vector<VRAMTracker::Rect> VRAMTracker::GetIntactUploads() const
{
  std::vector<Rect> rects;
  for (const Upload& upload : m_uploads)
  {
    if (!upload.data.empty() && upload.owned == upload.data.size())
      rects.push_back(Rect{upload.x, upload.y, upload.width, upload.height});
  }
  return rects;
}

std::vector<uint8_t> VRAMTracker::GetState() const
{
  std::vector<uint8_t> out;
  const auto put = [&out](const void* data, size_t size) {
    const uint8_t* bytes = static_cast<const uint8_t*>(data);
    out.insert(out.end(), bytes, bytes + size);
  };

  /* The latest first: if there is not enough room, those matter most. */
  std::vector<uint32_t> slots;
  for (uint32_t slot = NOBODY + 1; slot < MAX_UPLOADS; slot++)
  {
    if (!m_uploads[slot].data.empty())
      slots.push_back(slot);
  }
  std::sort(slots.begin(), slots.end(),
            [this](uint32_t a, uint32_t b) { return m_uploads[a].order > m_uploads[b].order; });

  const uint32_t count = static_cast<uint32_t>(slots.size());
  put(&count, sizeof(count));
  std::vector<bool> saved(MAX_UPLOADS);
  size_t data_size = 0;
  for (const uint32_t slot : slots)
  {
    const Upload& upload = m_uploads[slot];
    const size_t size = upload.data.size() * sizeof(uint16_t);
    const bool intact = upload.owned == upload.data.size();
    const bool has_data = !intact && data_size + size <= MAX_SAVED_DATA;
    saved[slot] = intact || has_data;
    /* Without texels, one that was partly overwritten can't come back. */
    const SavedUpload entry = {upload.x,
                               upload.y,
                               upload.width,
                               upload.height,
                               static_cast<uint16_t>(saved[slot] ? slot : NOBODY),
                               static_cast<uint16_t>(has_data)};
    put(&entry, sizeof(entry));
    if (has_data)
    {
      put(upload.data.data(), size);
      data_size += size;
    }
  }

  for (size_t i = 0; i < m_owner.size();)
  {
    const uint16_t owner = m_owner[i];
    const size_t start = i;
    while (i < m_owner.size() && m_owner[i] == owner)
      i++;
    const SavedRun run = {saved[owner] ? owner : NOBODY, static_cast<uint32_t>(i - start)};
    put(&run, sizeof(run));
  }
  return out;
}

bool VRAMTracker::SetState(const uint8_t* data, size_t size)
{
  const std::vector<uint16_t> texels = m_texels;
  Reset();
  m_texels = texels;

  const uint8_t* const end = data + size;
  const auto take = [&data, end](void* out, size_t bytes) {
    if (static_cast<size_t>(end - data) < bytes)
      return false;
    std::memcpy(out, data, bytes);
    data += bytes;
    return true;
  };
  const auto fail = [this, &texels]() {
    Reset();
    m_texels = texels;
    return false;
  };

  uint32_t count;
  if (!take(&count, sizeof(count)) || count >= MAX_UPLOADS)
    return fail();
  for (uint32_t i = 0; i < count; i++)
  {
    SavedUpload entry;
    if (!take(&entry, sizeof(entry)))
      return fail();
    if (entry.slot == NOBODY)
      continue;
    if (entry.slot >= MAX_UPLOADS || !m_uploads[entry.slot].data.empty() || entry.width == 0 || entry.height == 0 ||
        entry.x + entry.width > static_cast<int>(VRAM_WIDTH) || entry.y + entry.height > static_cast<int>(VRAM_HEIGHT))
      return fail();
    const size_t num_texels = static_cast<size_t>(entry.width) * entry.height;
    if (entry.has_data && static_cast<size_t>(end - data) < num_texels * sizeof(uint16_t))
      return fail();
    Upload& upload = m_uploads[entry.slot];
    upload.data.resize(num_texels);
    upload.x = entry.x;
    upload.y = entry.y;
    upload.width = entry.width;
    upload.height = entry.height;
    upload.order = count - i;
    if (entry.has_data)
    {
      take(upload.data.data(), num_texels * sizeof(uint16_t));
      continue;
    }
    for (uint32_t row = 0; row < entry.height; row++)
    {
      std::memcpy(&upload.data[static_cast<size_t>(row) * entry.width],
                  &m_texels[(entry.y + row) * VRAM_WIDTH + entry.x], entry.width * sizeof(uint16_t));
    }
  }
  m_order = count;

  for (size_t i = 0; i < m_owner.size();)
  {
    SavedRun run;
    if (!take(&run, sizeof(run)) || run.count == 0 || run.count > m_owner.size() - i || run.slot >= MAX_UPLOADS)
      return fail();
    if (run.slot != NOBODY)
    {
      Upload& upload = m_uploads[run.slot];
      if (upload.data.empty())
        return fail();
      for (size_t t = i; t < i + run.count; t++)
      {
        const uint32_t x = t % VRAM_WIDTH, y = static_cast<uint32_t>(t / VRAM_WIDTH);
        /* What it owns has to be what it shows: a readback takes one for the other. */
        if (x < upload.x || x >= static_cast<uint32_t>(upload.x + upload.width) || y < upload.y ||
            y >= static_cast<uint32_t>(upload.y + upload.height) ||
            upload.data[static_cast<size_t>(y - upload.y) * upload.width + (x - upload.x)] != m_texels[t])
          return fail();
        m_owner[t] = static_cast<uint16_t>(run.slot);
        m_cell_count[y >> CELL_SHIFT][x >> CELL_SHIFT]++;
        m_owned_cells[y >> CELL_SHIFT] |= UINT64_C(1) << (x >> CELL_SHIFT);
      }
      upload.owned += run.count;
    }
    i += run.count;
  }

  m_free.clear();
  for (uint32_t slot = MAX_UPLOADS - 1; slot > NOBODY; slot--)
  {
    if (m_uploads[slot].owned == 0)
      m_uploads[slot] = Upload();
    if (m_uploads[slot].data.empty())
      m_free.push_back(static_cast<uint16_t>(slot));
  }
  m_change++;
  return true;
}

/* ---- what is drawn ---- */

const VRAMTracker::View& VRAMTracker::GetView(Upload& upload, uint32_t x0, uint32_t x1, uint32_t depth,
                                              const HDTextures& textures)
{
  const uint32_t texels = (x1 - x0) << (2 - depth);
  View* view = nullptr;
  for (View& v : upload.views)
  {
    if (v.x0 == x0 && v.x1 == x1 && v.depth == depth)
      view = &v;
  }
  if (!view)
  {
    m_scratch.resize(static_cast<size_t>(x1 - x0) * upload.height);
    uint32_t low = 255, high = 0;
    const uint32_t shift = depth == 0 ? 4 : 8, mask = (1u << shift) - 1;
    uint16_t* out = m_scratch.data();
    for (uint32_t y = 0; y < upload.height; y++)
    {
      const uint16_t* row = &upload.data[static_cast<size_t>(y) * upload.width];
      for (uint32_t x = x0; x < x1; x++)
      {
        const uint32_t value = row[x];
        *out++ = row[x];
        for (uint32_t b = 0; b < 16; b += shift)
        {
          const uint32_t index = (value >> b) & mask;
          low = std::min(low, index);
          high = std::max(high, index);
        }
      }
    }
    upload.views.push_back(View{static_cast<uint16_t>(x0), static_cast<uint16_t>(x1), static_cast<uint8_t>(depth),
                                static_cast<uint8_t>(low), static_cast<uint8_t>(high), false,
                                textures.GetGeneration() - 1, xxh3_64(m_scratch.data(), m_scratch.size() * 2, 0)});
    view = &upload.views.back();
  }
  if (view->generation != textures.GetGeneration())
  {
    view->generation = textures.GetGeneration();
    view->replaced = textures.HasData(depth, view->hash, texels, upload.height);
  }
  return *view;
}

const HDTextures::Draw* VRAMTracker::Find(HDTextures& textures, uint32_t mode, uint32_t palette, uint32_t window_and_x,
                                          uint32_t window_and_y, uint32_t window_or_x, uint32_t window_or_y,
                                          uint32_t min_u, uint32_t min_v, uint32_t max_u, uint32_t max_v)
{
  const uint32_t depth = (mode >> 7) & 3;
  if (depth > 1)
    return nullptr;

  /* A texture window repeats one part of the page, wherever the coordinates point. */
  if (window_and_x != 0xFF)
  {
    min_u = window_or_x;
    max_u = min_u + window_and_x;
  }
  if (window_and_y != 0xFF)
  {
    min_v = window_or_y;
    max_v = min_v + window_and_y;
  }
  if (max_u > 255)
  {
    min_u = 0;
    max_u = 255;
  }
  if (max_v > 255)
  {
    min_v = 0;
    max_v = 255;
  }

  /* The same picture is usually drawn many times between two uploads. */
  const uint64_t key = static_cast<uint64_t>(mode & 0x1FF) | static_cast<uint64_t>(palette & 0x7FFF) << 9 |
                       static_cast<uint64_t>(min_u) << 24 | static_cast<uint64_t>(min_v) << 32 |
                       static_cast<uint64_t>(max_u) << 40 | static_cast<uint64_t>(max_v) << 48;
  Memo& memo = m_memo[(key * UINT64_C(0x9E3779B97F4A7C15)) >> 53];
  if (memo.key == key && memo.change == m_change)
    return memo.draw.count ? &memo.draw : nullptr;
  memo.key = key;
  memo.change = m_change;
  memo.draw.count = 0;

  const uint32_t page_x = (mode & 15) * 64, page_y = (mode & 16) ? 256 : 0, shift = 2 - depth;
  const uint32_t x0 = page_x + (min_u >> shift), x1 = std::min(page_x + (max_u >> shift), VRAM_WIDTH - 1);
  const uint32_t y0 = page_y + min_v, y1 = page_y + max_v;

  uint32_t slots[32];
  uint32_t num_slots = 0, last = NOBODY;
  for (uint32_t y = y0;; y = std::min(y + 8, y1))
  {
    for (uint32_t x = x0;; x = std::min(x + 4, x1))
    {
      const uint32_t slot = m_owner[y * VRAM_WIDTH + x];
      if (slot != NOBODY && slot != last && std::find(slots, slots + num_slots, slot) == slots + num_slots &&
          num_slots < countof(slots))
        slots[num_slots++] = slot;
      last = slot;
      if (x == x1)
        break;
    }
    if (y == y1)
      break;
  }
  /* The latest is what shows where two overlap. */
  std::sort(slots, slots + num_slots, [this](uint32_t a, uint32_t b) { return m_uploads[a].order > m_uploads[b].order; });

  uint16_t colors[256] = {};
  bool have_colors = false;
  const auto get_colors = [&]() {
    if (have_colors)
      return;
    const uint32_t clut_x = (palette & 0x3F) * 16, clut_y = (palette >> 6) & 0x1FF;
    const uint32_t count = std::min<uint32_t>(depth == 0 ? 16 : 256, VRAM_WIDTH - clut_x);
    std::memcpy(colors, &m_texels[clut_y * VRAM_WIDTH + clut_x], count * 2);
    have_colors = true;
  };
  const auto get_flagged = [&colors](uint32_t low, uint32_t high) {
    uint32_t flagged = 0;
    for (uint32_t c = low; c <= high; c++)
      flagged |= colors[c] >> 15;
    return flagged;
  };
  std::vector<const HDTextures::Part*> parts;
  uint32_t kept = 0;
  for (uint32_t i = 0; i < num_slots && memo.draw.count < HDTextures::MAX_REGIONS; i++)
  {
    Upload& upload = m_uploads[slots[i]];
    const uint32_t left = std::max<uint32_t>(upload.x, page_x);
    const uint32_t right = std::min<uint32_t>(upload.x + upload.width, page_x + (64u << depth));
    const uint32_t top = std::max<uint32_t>(upload.y, page_y);
    const uint32_t bottom = std::min<uint32_t>(upload.y + upload.height, page_y + 256);
    HDTextures::Region region = {};
    if (left >= right || top >= bottom)
      continue;

    const View& view = GetView(upload, left - upload.x, right - upload.x, depth, textures);
    if (view.replaced)
    {
      get_colors();
      const uint64_t hash = xxh3_64(colors + view.low, (view.high - view.low + 1) * 2, 0);
      HDTexture* texture = textures.Lookup(depth, view.hash, hash, (right - left) << shift, upload.height);
      if (texture)
      {
        const uint32_t state = texture->state;
        if (state == HDTexture::Idle)
          textures.Request(texture);
        else if (state == HDTexture::OnGPU)
          region.texture = texture;
        region.flagged = get_flagged(view.low, view.high);
      }
    }

    if (!region.texture && textures.HasParts())
    {
      if (!upload.hashed)
      {
        upload.hash = xxh3_64(upload.data.data(), upload.data.size() * 2, 0);
        upload.hashed = true;
      }
      const std::vector<HDTextures::Part>* all = textures.GetParts(depth, upload.hash, upload.width, upload.height);
      /* Where the upload starts, in texels of the page. */
      const int origin_x = (static_cast<int>(upload.x) - static_cast<int>(page_x)) * (1 << shift);
      const int origin_y = static_cast<int>(upload.y) - static_cast<int>(page_y);
      const auto drawn = [&](const HDTextures::Part& part) {
        return origin_x + part.x <= static_cast<int>(max_u) &&
               origin_x + part.x + part.width > static_cast<int>(min_u) &&
               origin_y + part.y <= static_cast<int>(max_v) && origin_y + part.y + part.height > static_cast<int>(min_v);
      };
      parts.clear();
      if (all)
      {
        get_colors();
        uint32_t low = 1, high = 0;
        uint64_t hash = 0, old_hash = 0;
        for (const HDTextures::Part& part : *all)
        {
          if (part.low != low || part.high != high)
          {
            low = part.low;
            high = part.high;
            hash = xxh3_64(colors + low, (high - low + 1) * 2, 0);
            /* DuckStation used to hash as many colours, but from the first one. */
            old_hash = low ? xxh3_64(colors, (high - low + 1) * 2, 0) : hash;
          }
          if (part.palette != hash && part.palette != old_hash)
            continue;
          if (part.texture->state == HDTexture::Idle && drawn(part))
            textures.Request(part.texture);
          if (part.texture->state == HDTexture::OnGPU)
            parts.push_back(&part);
        }
      }
      /* All of them if there is room, as primitives that share a list are drawn together. */
      const bool all_fit = memo.draw.count + parts.size() < HDTextures::MAX_REGIONS;
      /* What the pictures have to cover for the game's own one not to be needed. */
      const int need_left = std::max<int>(left - page_x, all_fit ? 0 : min_u >> shift) << shift;
      const int need_right = std::min<int>(right - page_x, all_fit ? 256 : (max_u >> shift) + 1) << shift;
      const int need_top = std::max<int>(top - page_y, all_fit ? 0 : min_v);
      const int need_bottom = std::min<int>(bottom - page_y, all_fit ? 256 : max_v + 1);
      int missing = std::max(need_right - need_left, 0) * std::max(need_bottom - need_top, 0);
      const uint32_t first = memo.draw.count;
      for (const HDTextures::Part* part : parts)
      {
        if (memo.draw.count == HDTextures::MAX_REGIONS)
          break;
        const int part_left = origin_x + part->x, part_top = origin_y + part->y;
        const int l = std::max(part_left, 0), r = std::min(part_left + part->width, 256);
        const int t = std::max(part_top, 0), b = std::min(part_top + part->height, 256);
        if (l >= r || t >= b || (!all_fit && !drawn(*part)))
          continue;
        /* Counted only if it doesn't overlap another, which is rare and at worst takes one more region. */
        const int need_width = std::min(r, need_right) - std::max(l, need_left);
        const int need_height = std::min(b, need_bottom) - std::max(t, need_top);
        const bool apart =
          std::none_of(&memo.draw.regions[first], &memo.draw.regions[memo.draw.count], [&](const HDTextures::Region& o) {
            const int ol = o.rect & 255, ot = o.rect >> 8 & 255;
            return l <= ol + static_cast<int>(o.rect >> 16 & 255) && r > ol &&
                   t <= ot + static_cast<int>(o.rect >> 24) && b > ot;
          });
        if (apart && need_width > 0 && need_height > 0)
          missing -= need_width * need_height;
        HDTextures::Region& out = memo.draw.regions[memo.draw.count++];
        out = {};
        out.texture = part->texture;
        out.rect = static_cast<uint32_t>(l | t << 8 | (r - l - 1) << 16) | static_cast<uint32_t>(b - t - 1) << 24;
        out.first_row = static_cast<uint16_t>(t - part_top);
        out.rows = part->height;
        out.first_column = static_cast<uint16_t>(l - part_left);
        out.columns = part->width;
        out.flagged = get_flagged(part->low, part->high);
        kept = memo.draw.count;
      }
      if (memo.draw.count > first && missing <= 0)
        continue;
      if (memo.draw.count == HDTextures::MAX_REGIONS)
        break;
    }

    /* The file shows the whole height of the upload, which can start in the page above. */
    region.first_row = static_cast<uint16_t>(top - upload.y);
    region.rows = upload.height;
    region.first_column = 0;
    region.columns = static_cast<uint16_t>((right - left) << shift);
    region.rect = (left - page_x) << shift | (top - page_y) << 8 | (((right - left) << shift) - 1) << 16 |
                  (bottom - top - 1) << 24;
    if (region.texture)
      kept = memo.draw.count + 1;
    memo.draw.regions[memo.draw.count++] = region;
  }
  /* The game's own pictures only matter in front of replaced ones. */
  memo.draw.count = kept;
  return kept ? &memo.draw : nullptr;
}
