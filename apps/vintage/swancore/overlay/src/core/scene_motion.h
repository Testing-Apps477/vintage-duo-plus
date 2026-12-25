#pragma once
#include <cstdint>
#include <vector>

/// How each part of the picture moved between a game's last two scenes, taken from the shapes it drew: the same
/// polygon or sprite is found in both, and where it went is exact. The app's frame smoothing starts from this instead of
/// only from what the finished pictures look like. It reads the draw commands and changes nothing.
class SceneMotion
{
public:
  static constexpr int GRID_WIDTH = 160;
  static constexpr int GRID_HEIGHT = 120;
  static constexpr int CELLS = GRID_WIDTH * GRID_HEIGHT;

  /// What is on the screen: a rectangle of VRAM, and where it sits in the whole picture.
  struct View
  {
    int32_t vram_left, vram_top, vram_width, vram_height;
    int32_t left, top, width, height;
  };

  void SetEnabled(bool enabled);
  bool IsEnabled() const { return m_enabled; }
  void Reset();

  /// A polygon (3 or 4 corners) or sprite (4) the game drew, at [x], [y] in VRAM. [look] is everything that makes it
  /// recognisable apart from where it is (its texture and colours); [solid] whether it hides what is behind it.
  void AddShape(const int32_t* x, const int32_t* y, uint32_t corners, uint64_t look, bool solid);

  /// Part of VRAM was copied: what was drawn there is now in both places.
  void Copy(int32_t src_x, int32_t src_y, int32_t dst_x, int32_t dst_y, int32_t width, int32_t height);

  /// Once per frame, with what is on the screen.
  void Show(const View& view);

  /// Counts the scenes that moved. [GetMotion] is between the last two of them.
  uint32_t GetSerial() const { return m_serial; }

  /// The motion on the grid, CELLS texels of 4 bytes: x then y, high byte first, 0x8000 + the move * 16384 as a part of the
  /// picture's width or height; all zero where nothing is known. [0]: where the older scene's things went, [1]: where the
  /// newer one's came from.
  const uint8_t* GetMotion(int direction) const { return m_motion[direction].data(); }

  static uint64_t Mix(uint64_t hash, uint64_t value)
  {
    hash = (hash ^ value) * UINT64_C(0x9E3779B97F4A7C15);
    return hash ^ (hash >> 32);
  }

private:
  struct Shape
  {
    uint64_t look;
    float x[4], y[4];
    int32_t match; // the same shape in the other scene, or -1
    uint8_t corners;
    bool solid;

    float CentreX() const;
    float CentreY() const;
  };

  static constexpr size_t MAX_SHAPES = 12000;

  void Match();
  float Moved() const;
  void Draw(const std::vector<Shape>& shapes, const std::vector<Shape>& others, std::vector<uint8_t>& out) const;
  void DrawTriangle(const Shape& shape, const Shape* other, int a, int b, int c, std::vector<uint8_t>& out) const;

  bool m_enabled = false;
  View m_view = {};
  std::vector<Shape> m_drawn; // since they were last on the screen, in VRAM's coordinates
  std::vector<Shape> m_older; // the last two scenes shown, in the picture's
  std::vector<Shape> m_newer;
  std::vector<Shape> m_next;
  std::vector<uint8_t> m_motion[2];
  uint32_t m_serial = 0;
};

extern SceneMotion g_scene_motion;
