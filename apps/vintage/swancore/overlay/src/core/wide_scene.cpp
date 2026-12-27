#include "wide_scene.h"
#include <algorithm>
#include <cmath>

WideScene g_wide_scene;

// A game that shows each picture in another part of VRAM than the last does so within this many frames.
static constexpr uint32_t STILL_FLIPPING = 8;
// Frames without much 3D before the picture goes back to 4:3: a pause menu shouldn't change its shape.
static constexpr uint32_t PATIENCE = 90;

// The GTE's results are 11 bits with a sign.
static constexpr int32_t GRID = 2048;

void WideScene::SetWanted(bool wanted)
{
  if (wanted == m_wanted)
    return;

  m_wanted = wanted;
  m_wide = false;
  // Games keep running on what is there, so the memory goes only when it isn't wanted.
  if (wanted)
    m_projected.assign(static_cast<size_t>(GRID) * GRID, 0);
  else
    m_projected = {};
  if (wanted)
    Reset();
}

void WideScene::Reset()
{
  m_cells.fill(Cell::Empty);
  m_since_flip = 0;
  m_without = 0;
  m_scene_shapes = 0;
  m_behind = 0;
  m_last_was_scene = false;
  m_on_top_next.clear();
  m_started = true;
}

void WideScene::Projected(int32_t x, int32_t y)
{
  m_projected[static_cast<size_t>(y & (GRID - 1)) * GRID + static_cast<size_t>(x & (GRID - 1))] = m_picture;
}

bool WideScene::IsProjected(int32_t x, int32_t y) const
{
  const uint16_t at = m_projected[static_cast<size_t>(y & (GRID - 1)) * GRID + static_cast<size_t>(x & (GRID - 1))];
  // A picture is drawn while the game works out the next one, or right after it did its own.
  const uint16_t window = (m_since_flip < STILL_FLIPPING) ? 1 : 5;
  return at != 0 && static_cast<uint16_t>(m_picture - at) <= window;
}

bool WideScene::IsProjected(uint32_t raw) const
{
  return IsProjected(static_cast<int32_t>(raw), static_cast<int32_t>(raw >> 16));
}

void WideScene::NewPicture()
{
  if (++m_picture == 0)
    m_picture = 1;
  m_last_scene_shapes = m_scene_shapes;
  m_scene_shapes = 0;
  m_last_behind = m_behind;
  m_behind = 0;
  m_on_top.swap(m_on_top_next);
  m_on_top_next.clear();
  std::sort(m_on_top.begin(), m_on_top.end());
  m_last_was_scene = false;
  m_started = false;
}

bool WideScene::Flip(const Rect& display)
{
  if (!m_wanted)
    return false;

  m_since_flip = 0;
  const bool changed = Decide(display);
  NewPicture();
  return changed;
}

bool WideScene::Scan(const Rect& display, bool colour24, bool disabled)
{
  if (!m_wanted)
  {
    m_shown_wide = false;
    return false;
  }

  if (m_since_flip < STILL_FLIPPING)
    m_since_flip++;
  m_without++;

  const bool changed = Decide(display);
  if (!disabled)
  {
    const Shares shares = Look(display);
    if (colour24) // only movies and pictures from the disc
      m_shown_wide = false;
    else if (shares.wide != shares.narrow)
      m_shown_wide = shares.wide > shares.narrow;
  }
  if (m_since_flip >= STILL_FLIPPING)
    NewPicture();
  return changed;
}

bool WideScene::Decide(const Rect& display)
{
  m_display = display;
  const Shares shares = Look(display);
  const bool painted = shares.uploaded >= 0.4f;
  bool wide = m_wide;
  if (painted)
  {
    wide = false;
  }
  else if (shares.scene >= 0.25f)
  {
    wide = true;
    m_without = 0;
  }
  else if (shares.scene >= 0.1f)
  {
    m_without = 0;
  }
  else if (m_without > PATIENCE)
  {
    wide = false;
  }

  if (shares.scene >= 0.1f)
    m_surrounds = shares.sides >= 0.25f;
  if (wide == m_wide)
    return false;
  m_wide = wide;
  return true;
}

WideScene::Shares WideScene::Look(const Rect& display) const
{
  const int32_t side = display.Width() / 8;
  int32_t all = 0, scene = 0, uploaded = 0, sides = 0, scene_sides = 0;
  Shares shares = {};
  for (int32_t row = display.top / CELL; row < ROWS && row * CELL + CELL / 2 < display.bottom; row++)
  {
    for (int32_t column = display.left / CELL; column < COLUMNS && column * CELL + CELL / 2 < display.right; column++)
    {
      const Cell what = m_cells[row * COLUMNS + column];
      const bool is_scene = what == Cell::Scene || what == Cell::SceneWide;
      const int32_t x = column * CELL + CELL / 2 - display.left;
      all++;
      scene += is_scene;
      uploaded += what == Cell::Uploaded;
      if (x < side || x >= display.Width() - side)
      {
        sides++;
        scene_sides += is_scene;
      }
      shares.wide += what == Cell::FlatWide || what == Cell::SceneWide;
      shares.narrow += what == Cell::Uploaded || what == Cell::Flat || what == Cell::Scene;
    }
  }
  if (all > 0)
  {
    shares.scene = static_cast<float>(scene) / static_cast<float>(all);
    shares.uploaded = static_cast<float>(uploaded) / static_cast<float>(all);
  }
  if (sides > 0)
    shares.sides = static_cast<float>(scene_sides) / static_cast<float>(sides);
  return shares;
}

void WideScene::SetArea(const Rect& area, int32_t offset_x)
{
  if (!m_wanted)
    return;

  m_area = area;
  m_window = false;
  m_on_screen = true;
  const int32_t shown = m_display.Width();
  const int32_t width = area.Width();
  if (width * 10 > shown * 13)
  {
    // The game left the area open, to all of VRAM at most.
    const bool beside = offset_x < m_display.left || offset_x >= m_display.right;
    const int32_t left = beside ? offset_x : m_display.left;
    m_buffer = {left, area.top, left + shown, area.bottom};
  }
  else if (width * 10 >= shown * 8)
  {
    m_buffer = area;
  }
  else if (area.left < m_buffer.left || area.right > m_buffer.right || area.top < m_buffer.top || area.bottom > m_buffer.bottom)
  {
    m_on_screen = false;
  }
  else if (width * 10 >= shown * 4 && width * 10 <= shown * 6 && area.Height() * 10 >= m_display.Height() * 4 &&
           (area.left - m_buffer.left <= 8 || m_buffer.right - area.right <= 8))
  {
    // One player's half of the screen, with a view and a middle of its own.
    m_centre = static_cast<float>(area.left + area.right) * 0.5f;
    m_view_width = static_cast<float>(width);
    return;
  }
  else
  {
    m_window = true;
  }
  m_centre = static_cast<float>(m_buffer.left + m_buffer.right) * 0.5f;
  m_view_width = static_cast<float>(m_buffer.Width());
}

WideScene::Rect WideScene::GetScissor(const Rect& area) const
{
  if (!m_wide || !m_on_screen || !m_window)
    return area;

  const Squeeze squeeze{m_centre, true};
  Rect out = area;
  out.left = static_cast<int32_t>(std::floor(squeeze(static_cast<float>(area.left))));
  out.right = static_cast<int32_t>(std::ceil(squeeze(static_cast<float>(area.right))));
  if (m_window_scene)
  {
    out.left = std::min(area.left, out.left);
    out.right = std::max(area.right, out.right);
  }
  return out;
}

bool WideScene::TakeStaleSides(Rect* left, Rect* right)
{
  if (m_started || !m_on_screen || m_window || !m_wide)
    return false;

  m_started = true;
  // A picture drawn in place takes several frames, and this may be the middle of it.
  if (m_since_flip >= STILL_FLIPPING && m_surrounds)
    return false;

  const int32_t side = m_buffer.Width() / 8;
  // Not all of an area that was left open: other pictures and textures are there.
  const int32_t top = (m_buffer.Height() > m_display.Height() * 13 / 10) ? m_display.top : m_buffer.top;
  const int32_t bottom = std::min(m_buffer.bottom, top + m_display.Height());
  *left = {m_buffer.left, top, m_buffer.left + side, bottom};
  *right = {m_buffer.right - side, top, m_buffer.right, bottom};
  for (int32_t row = top / CELL; row < ROWS && row * CELL + CELL / 2 < bottom; row++)
  {
    for (int32_t x = CELL / 2; x < side; x += CELL)
    {
      for (const int32_t at : {m_buffer.left + x, m_buffer.right - 1 - x})
      {
        if (m_cells[row * COLUMNS + (at & (VRAM_W - 1)) / CELL] != Cell::Empty)
          return true;
      }
    }
  }
  return false;
}

bool WideScene::WasOnTop(uint64_t place) const
{
  return std::binary_search(m_on_top.begin(), m_on_top.end(), place);
}

bool WideScene::IsBillboard(const Shape& shape, uint64_t place) const
{
  // A tree or a spark in the scene: the game projects one point of it and draws a flat picture around there. Hearts and
  // text lie over such a point only by chance, and come after the scene at the same place each time.
  if (m_scene_shapes == 0 || WasOnTop(place))
    return false;

  const int32_t offset_x = shape.x[0] - static_cast<int16_t>(shape.raw[0] & 0xFFFF);
  const int32_t offset_y = shape.y[0] - static_cast<int16_t>(shape.raw[0] >> 16);
  const auto [left, right] = std::minmax_element(shape.x, shape.x + shape.corners);
  const auto [top, bottom] = std::minmax_element(shape.y, shape.y + shape.corners);
  const int32_t middle = *left + (*right - *left) / 2 - offset_x;
  return IsProjected(middle, *top - offset_y) || IsProjected(middle, *top + (*bottom - *top) / 2 - offset_y) ||
         IsProjected(middle, *bottom - offset_y);
}

bool WideScene::FindPicture(const Rect& texture, float* centre) const
{
  if (texture.Width() <= 0 || texture.Height() <= 0)
    return false;

  const int32_t x = ((texture.left + texture.right) / 2) & (VRAM_W - 1), y = ((texture.top + texture.bottom) / 2) & (VRAM_H - 1);
  const Cell what = m_cells[y / CELL * COLUMNS + x / CELL];
  if (what != Cell::FlatWide && what != Cell::SceneWide)
    return false;

  for (const Rect& picture : {m_buffer, m_display})
  {
    if (x >= picture.left && x < picture.right && y >= picture.top && y < picture.bottom)
    {
      *centre = static_cast<float>(picture.left + picture.right) * 0.5f;
      return true;
    }
  }
  return false;
}

WideScene::Squeeze WideScene::Draw(const Shape& shape, bool* clip_changed)
{
  *clip_changed = false;
  if (!m_on_screen)
  {
    // A texture is made here now, whatever it was before.
    if (shape.solid)
    {
      const auto [left, right] = std::minmax_element(shape.x, shape.x + shape.corners);
      const auto [top, bottom] = std::minmax_element(shape.y, shape.y + shape.corners);
      const Rect drawn = {std::max(*left, m_area.left), std::max(*top, m_area.top), std::min(*right, m_area.right),
                          std::min(*bottom, m_area.bottom)};
      if (drawn.Width() > 0 && drawn.Height() > 0)
        Mark(drawn, Cell::Flat);
    }
    return {};
  }

  uint32_t projected = 0;
  if (!shape.sprite)
  {
    for (uint32_t i = 0; i < shape.corners; i++)
      projected += IsProjected(shape.raw[i]);
  }

  const auto [left, right] = std::minmax_element(shape.x, shape.x + shape.corners);
  const auto [top, bottom] = std::minmax_element(shape.y, shape.y + shape.corners);
  bool upright = shape.corners == 4;
  for (uint32_t i = 0; i < shape.corners; i++)
    upright = upright && (shape.x[i] == *left || shape.x[i] == *right) && (shape.y[i] == *top || shape.y[i] == *bottom);

  // Among this many projected points a flat shape hits one by chance now and then, but not several. One of a scene's own
  // may have lost all but one, where the game cut it off at the edge of the view.
  bool scene = projected >= (upright ? 3u : 2u);
  if (!scene && !upright && projected == 1)
    scene = m_last_was_scene;
  const uint64_t place = static_cast<uint64_t>(shape.raw[0]) << 32 | static_cast<uint32_t>((*right - *left) << 16 | (*bottom - *top));
  const bool billboard = !scene && upright && IsBillboard(shape, place);

  Squeeze squeeze;
  if (m_wide && !scene)
  {
    // Fades, plain backgrounds and black bars cover the whole width. So does the sky behind a scene, or anything else that
    // fills the picture there: it keeps its shape, and goes on at the sides as in a mirror.
    const int32_t slack = m_buffer.Width() / 32;
    const bool covers = !m_window && !shape.textured && *left <= m_area.left + slack && *right >= m_area.right - slack;
    const bool fills = m_last_behind * 10 >= static_cast<int64_t>(m_display.Width()) * m_display.Height() * 6;
    squeeze.on = !covers;
    squeeze.mirrored = !covers && !m_window && m_scene_shapes == 0 && m_last_scene_shapes != 0 && (m_surrounds || fills) &&
                       !WasOnTop(place);
    squeeze.left = m_centre - m_view_width * 0.375f;
    squeeze.right = m_centre + m_view_width * 0.375f;
    squeeze.side = m_view_width * 0.125f;

    // Blurs and glows are drawn with the picture itself as a texture. Where it goes back to the same place, or the last
    // picture does, all of it fits as it is.
    if (squeeze.on && FindPicture(shape.texture, &squeeze.picture_centre))
    {
      const float from = static_cast<float>(shape.texture.left + shape.texture.right) * 0.5f - squeeze.picture_centre;
      const float to = static_cast<float>(*left + *right) * 0.5f - m_centre;
      const bool same_place = std::abs(to - from) <= CELL && std::abs((*right - *left) - shape.texture.Width()) <= CELL;
      squeeze.on = !same_place;
      squeeze.picture = !same_place;
      squeeze.mirrored = squeeze.mirrored && !same_place;
    }
    squeeze.centre = billboard ? static_cast<float>(*left + *right) * 0.5f : m_centre;
  }

  if (scene)
  {
    m_scene_shapes++;
    m_on_top_next.clear();
  }
  else if (!billboard)
  {
    m_on_top_next.push_back(place);
  }
  m_last_was_scene = scene || billboard;

  if (m_scene_shapes == 0)
  {
    const int64_t width = std::min(*right, m_area.right) - std::max(*left, m_area.left);
    const int64_t height = std::min(*bottom, m_area.bottom) - std::max(*top, m_area.top);
    if (width > 0 && height > 0)
      m_behind += width * height;
  }
  if (m_window && m_window_scene != m_last_was_scene)
  {
    m_window_scene = m_last_was_scene;
    *clip_changed = m_wide;
  }

  if (shape.solid)
  {
    const Cell what = scene ? (m_wide ? Cell::SceneWide : Cell::Scene) : (m_wide ? Cell::FlatWide : Cell::Flat);
    float x[4];
    for (uint32_t i = 0; i < shape.corners; i++)
      x[i] = squeeze.mirrored ? static_cast<float>(shape.x[i]) : squeeze(static_cast<float>(shape.x[i]));
    if (shape.corners >= 3)
      MarkTriangle(x, shape.y, what);
    if (shape.corners == 4)
      MarkTriangle(x + 1, shape.y + 1, what);
  }
  return squeeze;
}

void WideScene::MarkTriangle(const float* x, const int32_t* y, Cell what)
{
  const float left = std::max(std::min({x[0], x[1], x[2]}), static_cast<float>(m_area.left));
  const float right = std::min(std::max({x[0], x[1], x[2]}), static_cast<float>(m_area.right));
  const int32_t top = std::max(std::min({y[0], y[1], y[2]}), m_area.top);
  const int32_t bottom = std::min(std::max({y[0], y[1], y[2]}), m_area.bottom);
  // The first cell whose middle is in it.
  const int32_t first_column = std::max(static_cast<int32_t>(std::ceil((left - CELL / 2) / CELL)), 0);
  const int32_t first_row = (std::max(top, 0) + CELL / 2 - 1) / CELL;
  for (int32_t row = first_row; row < ROWS && row * CELL + CELL / 2 < bottom; row++)
  {
    const float py = static_cast<float>(row * CELL + CELL / 2);
    for (int32_t column = first_column; column < COLUMNS && static_cast<float>(column * CELL + CELL / 2) < right; column++)
    {
      const float px = static_cast<float>(column * CELL + CELL / 2);
      bool before = false, after = false;
      for (int i = 0; i < 3; i++)
      {
        const int j = (i + 1) % 3;
        const float edge = (x[j] - x[i]) * (py - static_cast<float>(y[i])) - static_cast<float>(y[j] - y[i]) * (px - x[i]);
        before = before || edge < 0.0f;
        after = after || edge > 0.0f;
      }
      if (!(before && after))
        m_cells[row * COLUMNS + column] = what;
    }
  }
}

void WideScene::Mark(const Rect& rect, Cell what)
{
  for (int32_t row = (rect.top + CELL / 2 - 1) / CELL; row * CELL + CELL / 2 < rect.bottom; row++)
  {
    for (int32_t column = (rect.left + CELL / 2 - 1) / CELL; column * CELL + CELL / 2 < rect.right; column++)
      m_cells[(row % ROWS) * COLUMNS + column % COLUMNS] = what;
  }
}

void WideScene::Fill(int32_t x, int32_t y, int32_t width, int32_t height)
{
  if (m_wanted)
    Mark({x, y, x + width, y + height}, Cell::Empty);
}

void WideScene::Upload(int32_t x, int32_t y, int32_t width, int32_t height)
{
  if (!m_wanted)
    return;

  // All of it at once is a state being loaded.
  if (width >= VRAM_W && height >= VRAM_H)
    m_cells.fill(Cell::Empty);
  else
    Mark({x, y, x + width, y + height}, Cell::Uploaded);
}

void WideScene::Copy(int32_t src_x, int32_t src_y, int32_t dst_x, int32_t dst_y, int32_t width, int32_t height)
{
  if (!m_wanted)
    return;

  const std::array<Cell, COLUMNS * ROWS> from = m_cells;
  for (int32_t row = (dst_y + CELL / 2 - 1) / CELL; row * CELL + CELL / 2 < dst_y + height; row++)
  {
    const int32_t y = ((row * CELL + CELL / 2 - dst_y + src_y) & (VRAM_H - 1)) / CELL;
    for (int32_t column = (dst_x + CELL / 2 - 1) / CELL; column * CELL + CELL / 2 < dst_x + width; column++)
    {
      const int32_t x = ((column * CELL + CELL / 2 - dst_x + src_x) & (VRAM_W - 1)) / CELL;
      m_cells[(row % ROWS) * COLUMNS + column % COLUMNS] = from[y * COLUMNS + x];
    }
  }
}
