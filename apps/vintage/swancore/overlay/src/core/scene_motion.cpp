#include "scene_motion.h"
#include <algorithm>
#include <cmath>

SceneMotion g_scene_motion;

float SceneMotion::Shape::CentreX() const
{
  float sum = 0.0f;
  for (int i = 0; i < corners; i++)
    sum += x[i];
  return sum / corners;
}

float SceneMotion::Shape::CentreY() const
{
  float sum = 0.0f;
  for (int i = 0; i < corners; i++)
    sum += y[i];
  return sum / corners;
}

void SceneMotion::SetEnabled(bool enabled)
{
  if (m_enabled == enabled)
    return;
  m_enabled = enabled;
  Reset();
}

void SceneMotion::Reset()
{
  m_view = {};
  m_drawn.clear();
  m_older.clear();
  m_newer.clear();
  for (std::vector<uint8_t>& motion : m_motion)
    motion.assign(CELLS * 4, 0);
  // Two apart from the last: no pair of pictures spans this.
  m_serial += 2;
}

void SceneMotion::AddShape(const int32_t* x, const int32_t* y, uint32_t corners, uint64_t look, bool solid)
{
  if (!m_enabled)
    return;
  // Drawn and never shown (a game that draws elsewhere): the older half goes.
  if (m_drawn.size() >= MAX_SHAPES)
    m_drawn.erase(m_drawn.begin(), m_drawn.begin() + MAX_SHAPES / 2);
  Shape shape = {};
  shape.look = Mix(look, corners);
  shape.corners = static_cast<uint8_t>(corners);
  shape.solid = solid;
  shape.match = -1;
  for (uint32_t i = 0; i < corners; i++)
  {
    shape.x[i] = static_cast<float>(x[i]);
    shape.y[i] = static_cast<float>(y[i]);
  }
  m_drawn.push_back(shape);
}

void SceneMotion::Copy(int32_t src_x, int32_t src_y, int32_t dst_x, int32_t dst_y, int32_t width, int32_t height)
{
  if (!m_enabled)
    return;
  const size_t count = m_drawn.size();
  for (size_t i = 0; i < count && m_drawn.size() < MAX_SHAPES; i++)
  {
    Shape shape = m_drawn[i];
    const float x = shape.CentreX() - static_cast<float>(src_x);
    const float y = shape.CentreY() - static_cast<float>(src_y);
    if (x < 0.0f || y < 0.0f || x >= static_cast<float>(width) || y >= static_cast<float>(height))
      continue;
    for (int k = 0; k < shape.corners; k++)
    {
      shape.x[k] += static_cast<float>(dst_x - src_x);
      shape.y[k] += static_cast<float>(dst_y - src_y);
    }
    m_drawn.push_back(shape);
  }
}

void SceneMotion::Show(const View& view)
{
  if (!m_enabled || view.vram_width <= 0 || view.vram_height <= 0 || view.width <= 0 || view.height <= 0)
    return;
  const bool flipped = view.vram_left != m_view.vram_left || view.vram_top != m_view.vram_top;
  if (view.width != m_view.width || view.height != m_view.height || view.left != m_view.left || view.top != m_view.top)
  {
    // Another picture size: nothing carries over.
    m_older.clear();
    m_newer.clear();
    m_serial += 2;
  }
  m_view = view;

  // What was drawn in the part now on the screen leaves the list, moved to the picture's coordinates.
  m_next.clear();
  size_t kept = 0;
  const float right = static_cast<float>(view.vram_left + view.vram_width);
  const float bottom = static_cast<float>(view.vram_top + view.vram_height);
  for (Shape& shape : m_drawn)
  {
    const auto [min_x, max_x] = std::minmax_element(shape.x, shape.x + shape.corners);
    const auto [min_y, max_y] = std::minmax_element(shape.y, shape.y + shape.corners);
    const bool inside = *max_x >= static_cast<float>(view.vram_left) && *min_x < right &&
                        *max_y >= static_cast<float>(view.vram_top) && *min_y < bottom;
    if (!inside)
    {
      m_drawn[kept++] = shape;
      continue;
    }
    for (int k = 0; k < shape.corners; k++)
    {
      shape.x[k] += static_cast<float>(view.left - view.vram_left);
      shape.y[k] += static_cast<float>(view.top - view.vram_top);
    }
    m_next.push_back(shape);
  }
  m_drawn.resize(kept);

  // Drawn straight onto the screen: a menu over the same scene.
  if (!flipped || m_next.empty())
    return;

  m_older.swap(m_newer);
  m_newer.swap(m_next);
  Match();
  if (!m_older.empty() && Moved() < 0.002f)
  {
    // The same scene again (in the other buffer): the last motion still stands for the last two that differ.
    return;
  }
  m_serial++;
  Draw(m_older, m_newer, m_motion[0]);
  Draw(m_newer, m_older, m_motion[1]);
}

void SceneMotion::Match()
{
  for (Shape& shape : m_older)
    shape.match = -1;
  for (Shape& shape : m_newer)
    shape.match = -1;
  if (m_older.empty() || m_newer.empty())
    return;

  using Order = std::vector<uint32_t>;
  const auto sorted = [](const std::vector<Shape>& shapes) {
    Order order(shapes.size());
    for (uint32_t i = 0; i < order.size(); i++)
      order[i] = i;
    std::stable_sort(order.begin(), order.end(), [&](uint32_t a, uint32_t b) { return shapes[a].look < shapes[b].look; });
    return order;
  };
  const Order older = sorted(m_older);
  const Order newer = sorted(m_newer);

  // How far apart in form two shapes are, for their size: a turning one changes a little, another one altogether.
  const auto unlike = [](const Shape& a, const Shape& b) {
    float apart = 0.0f, size = 0.0f;
    for (int i = 1; i < a.corners; i++)
    {
      const float ax = a.x[i] - a.x[0], ay = a.y[i] - a.y[0];
      const float bx = b.x[i] - b.x[0], by = b.y[i] - b.y[0];
      apart += std::hypot(ax - bx, ay - by);
      size += std::hypot(ax, ay) + std::hypot(bx, by);
    }
    return apart / (size * 0.5f + 6.0f);
  };
  constexpr float MOST_UNLIKE = 0.7f;

  struct Known
  {
    float x, y, dx, dy;
  };
  std::vector<Known> known;
  struct Group
  {
    size_t older_begin, older_end, newer_begin, newer_end;
  };
  std::vector<Group> several;

  // First the shapes that look like no other.
  for (size_t a = 0, b = 0; a < older.size() && b < newer.size();)
  {
    const uint64_t la = m_older[older[a]].look, lb = m_newer[newer[b]].look;
    if (la != lb)
    {
      (la < lb ? a : b)++;
      continue;
    }
    size_t a_end = a, b_end = b;
    while (a_end < older.size() && m_older[older[a_end]].look == la)
      a_end++;
    while (b_end < newer.size() && m_newer[newer[b_end]].look == la)
      b_end++;
    if (a_end - a == 1 && b_end - b == 1)
    {
      Shape& was = m_older[older[a]];
      Shape& is = m_newer[newer[b]];
      if (unlike(was, is) < MOST_UNLIKE)
      {
        was.match = static_cast<int32_t>(newer[b]);
        is.match = static_cast<int32_t>(older[a]);
        known.push_back({is.CentreX(), is.CentreY(), is.CentreX() - was.CentreX(), is.CentreY() - was.CentreY()});
      }
    }
    else
    {
      several.push_back({a, a_end, b, b_end});
    }
    a = a_end;
    b = b_end;
  }

  // Then the ones that come more than once (a floor's tiles, one colour all over a body): each is the one nearest to
  // where the known shapes around it say it came from.
  constexpr size_t MOST_KNOWN = 400;
  constexpr size_t MOST_ALIKE = 256;
  struct Pair
  {
    float cost;
    uint32_t older, newer;
  };
  std::vector<Pair> pairs;
  const size_t skip = known.size() / MOST_KNOWN + 1;
  for (const Group& group : several)
  {
    if (group.older_end - group.older_begin > MOST_ALIKE || group.newer_end - group.newer_begin > MOST_ALIKE)
      continue;
    pairs.clear();
    for (size_t b = group.newer_begin; b < group.newer_end; b++)
    {
      const Shape& is = m_newer[newer[b]];
      const float x = is.CentreX(), y = is.CentreY();
      float dx = 0.0f, dy = 0.0f, weight = 1e-6f;
      for (size_t k = 0; k < known.size(); k += skip)
      {
        const float ox = known[k].x - x, oy = known[k].y - y;
        const float near = 1.0f / (ox * ox + oy * oy + 4.0f);
        const float w = near * near;
        dx += known[k].dx * w;
        dy += known[k].dy * w;
        weight += w;
      }
      dx /= weight;
      dy /= weight;
      for (size_t a = group.older_begin; a < group.older_end; a++)
      {
        const Shape& was = m_older[older[a]];
        const float odd = unlike(was, is);
        const float far = std::hypot(was.CentreX() + dx - x, was.CentreY() + dy - y);
        if (odd < MOST_UNLIKE && far < 48.0f)
          pairs.push_back({far + odd * 16.0f, older[a], newer[b]});
      }
    }
    std::sort(pairs.begin(), pairs.end(), [](const Pair& a, const Pair& b) { return a.cost < b.cost; });
    for (const Pair& pair : pairs)
    {
      Shape& was = m_older[pair.older];
      Shape& is = m_newer[pair.newer];
      if (was.match >= 0 || is.match >= 0)
        continue;
      was.match = static_cast<int32_t>(pair.newer);
      is.match = static_cast<int32_t>(pair.older);
    }
  }
}

/// How much of the newer scene moved, or has no match: 0 to about 1.
float SceneMotion::Moved() const
{
  float all = 0.0f, moved = 0.0f;
  for (const Shape& shape : m_newer)
  {
    const auto [min_x, max_x] = std::minmax_element(shape.x, shape.x + shape.corners);
    const auto [min_y, max_y] = std::minmax_element(shape.y, shape.y + shape.corners);
    const float area = (*max_x - *min_x) * (*max_y - *min_y);
    all += area;
    if (shape.match < 0)
    {
      moved += area;
      continue;
    }
    const Shape& was = m_older[shape.match];
    for (int i = 0; i < shape.corners; i++)
    {
      if (shape.x[i] != was.x[i] || shape.y[i] != was.y[i])
      {
        moved += area;
        break;
      }
    }
  }
  return all > 0.0f ? moved / all : 0.0f;
}

void SceneMotion::Draw(const std::vector<Shape>& shapes, const std::vector<Shape>& others, std::vector<uint8_t>& out) const
{
  std::fill(out.begin(), out.end(), static_cast<uint8_t>(0));
  // In the order the game drew them, so what is in front ends up on top.
  for (const Shape& shape : shapes)
  {
    if (!shape.solid)
      continue;
    const Shape* other = shape.match >= 0 ? &others[shape.match] : nullptr;
    DrawTriangle(shape, other, 0, 1, 2, out);
    if (shape.corners == 4)
      DrawTriangle(shape, other, 2, 1, 3, out);
  }
}

void SceneMotion::DrawTriangle(const Shape& shape, const Shape* other, int a, int b, int c, std::vector<uint8_t>& out) const
{
  const float to_x = static_cast<float>(GRID_WIDTH) / static_cast<float>(m_view.width);
  const float to_y = static_cast<float>(GRID_HEIGHT) / static_cast<float>(m_view.height);
  const float x0 = shape.x[a] * to_x, y0 = shape.y[a] * to_y;
  const float x1 = shape.x[b] * to_x, y1 = shape.y[b] * to_y;
  const float x2 = shape.x[c] * to_x, y2 = shape.y[c] * to_y;
  const float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
  if (std::fabs(area) < 1e-4f)
    return;

  float mx[3] = {}, my[3] = {};
  if (other)
  {
    const int corner[3] = {a, b, c};
    for (int i = 0; i < 3; i++)
    {
      mx[i] = (other->x[corner[i]] - shape.x[corner[i]]) / static_cast<float>(m_view.width) * 16384.0f;
      my[i] = (other->y[corner[i]] - shape.y[corner[i]]) / static_cast<float>(m_view.height) * 16384.0f;
    }
  }

  const int left = std::max(0, static_cast<int>(std::ceil(std::min({x0, x1, x2}) - 0.5f)));
  const int right = std::min(GRID_WIDTH - 1, static_cast<int>(std::floor(std::max({x0, x1, x2}) - 0.5f)));
  const int top = std::max(0, static_cast<int>(std::ceil(std::min({y0, y1, y2}) - 0.5f)));
  const int bottom = std::min(GRID_HEIGHT - 1, static_cast<int>(std::floor(std::max({y0, y1, y2}) - 0.5f)));
  for (int y = top; y <= bottom; y++)
  {
    const float py = static_cast<float>(y) + 0.5f;
    for (int x = left; x <= right; x++)
    {
      const float px = static_cast<float>(x) + 0.5f;
      const float w1 = ((px - x0) * (y2 - y0) - (x2 - x0) * (py - y0)) / area;
      const float w2 = ((x1 - x0) * (py - y0) - (px - x0) * (y1 - y0)) / area;
      const float w0 = 1.0f - w1 - w2;
      if (w0 < 0.0f || w1 < 0.0f || w2 < 0.0f)
        continue;
      uint8_t* cell = &out[(y * GRID_WIDTH + x) * 4];
      if (!other)
      {
        cell[0] = cell[1] = cell[2] = cell[3] = 0;
        continue;
      }
      const auto encode = [](float value) {
        return static_cast<uint32_t>(std::clamp(static_cast<int>(std::lround(value)) + 32768, 1, 65535));
      };
      const uint32_t ex = encode(mx[0] * w0 + mx[1] * w1 + mx[2] * w2);
      const uint32_t ey = encode(my[0] * w0 + my[1] * w1 + my[2] * w2);
      cell[0] = static_cast<uint8_t>(ex >> 8);
      cell[1] = static_cast<uint8_t>(ex);
      cell[2] = static_cast<uint8_t>(ey >> 8);
      cell[3] = static_cast<uint8_t>(ey);
    }
  }
}
