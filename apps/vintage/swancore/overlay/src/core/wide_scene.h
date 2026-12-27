#pragma once
#include <array>
#include <cstdint>
#include <vector>

/// Widescreen that shows more of the scene instead of a stretched picture: the GTE projects the 3D view at 3/4 of its width,
/// so it is right on a 16:9 picture. A game draws the rest (hearts, text, menus, sprites) at places of its own, and that
/// is drawn at 3/4 of its width here, so it keeps its shape.
///
/// The console has only 2D shapes, so which is which is told by their corners: those of a 3D shape are where the GTE just
/// projected something. The picture is kept as a coarse grid of what drew each part. A game or scene without much 3D (a 2D
/// game, a movie, a room painted on the disc) stays 4:3, because there is nothing to show beside it.
class WideScene
{
public:
  /// A rectangle of VRAM; [right] and [bottom] are past the end.
  struct Rect
  {
    int32_t left, top, right, bottom;
    int32_t Width() const { return right - left; }
    int32_t Height() const { return bottom - top; }
  };

  /// A shape the game draws. [x], [y]: its corners in VRAM. [raw]: as the game sent them, before the drawing offset.
  struct Shape
  {
    const int32_t* x;
    const int32_t* y;
    const uint32_t* raw;
    uint32_t corners;
    bool sprite; ///< a rectangle command: only its first corner was sent
    bool textured;
    bool solid; ///< hides what is behind it
    /// What part of VRAM its texture is, when that may be a picture: empty if its colours come from a palette.
    Rect texture = {};
  };

  /// What to do with the x of a shape's corners.
  struct Squeeze
  {
    float centre = 0.0f;
    bool on = false;
    /// The sky behind a scene: what is between [left] and [right] shows, with its mirror image beside it, [side] wide.
    bool mirrored = false;
    float left = 0.0f, right = 0.0f, side = 0.0f;
    /// The texture is part of a picture, which was squeezed about [picture_centre] when it was drawn.
    bool picture = false;
    float picture_centre = 0.0f;
    float operator()(float x) const { return on ? centre + (x - centre) * 0.75f : x; }
  };

  void SetWanted(bool wanted);
  /// Whether anything is looked at: false costs nothing and changes nothing.
  bool IsWanted() const { return m_wanted; }
  /// Whether the game is drawn for a 16:9 picture now.
  bool IsWide() const { return m_wide; }
  /// Whether what is on the screen was drawn for one.
  bool IsShownWide() const { return m_shown_wide; }
  /// After a state was loaded: what is in VRAM isn't known.
  void Reset();

  /// The GTE projected a point to [x], [y].
  void Projected(int32_t x, int32_t y);

  /// The game shows another part of VRAM. True when [IsWide] changed.
  bool Flip(const Rect& display);
  /// The picture is sent to the screen. True when [IsWide] changed.
  bool Scan(const Rect& display, bool colour24, bool disabled);

  /// Where the game draws from now on.
  void SetArea(const Rect& area, int32_t offset_x);
  /// The part of VRAM that the shapes [Draw] was asked about last may be drawn to: a small window is squeezed with them.
  Rect GetScissor(const Rect& area) const;

  /// Before the first shape of a picture: the strips at both sides, when old pixels would stay there.
  bool TakeStaleSides(Rect* left, Rect* right);
  /// How to draw a shape. [clip_changed]: [GetScissor] is another one from this shape on.
  Squeeze Draw(const Shape& shape, bool* clip_changed);

  void Fill(int32_t x, int32_t y, int32_t width, int32_t height);
  void Upload(int32_t x, int32_t y, int32_t width, int32_t height);
  void Copy(int32_t src_x, int32_t src_y, int32_t dst_x, int32_t dst_y, int32_t width, int32_t height);

private:
  static constexpr int32_t VRAM_W = 1024, VRAM_H = 512, CELL = 16;
  static constexpr int32_t COLUMNS = VRAM_W / CELL, ROWS = VRAM_H / CELL;

  /// What drew the middle of a cell.
  enum class Cell : uint8_t
  {
    Empty,
    Uploaded,
    Flat,
    FlatWide,
    Scene,
    SceneWide,
  };
  struct Shares
  {
    float scene, uploaded, sides; ///< parts of the picture, and the 3D scene's part of its outer eighths
    int32_t wide, narrow;         ///< cells
  };

  bool IsProjected(int32_t x, int32_t y) const;
  bool IsProjected(uint32_t raw) const;
  bool WasOnTop(uint64_t place) const;
  bool FindPicture(const Rect& texture, float* centre) const;
  bool IsBillboard(const Shape& shape, uint64_t place) const;
  void NewPicture();
  bool Decide(const Rect& display);
  Shares Look(const Rect& display) const;
  void Mark(const Rect& rect, Cell what);
  void MarkTriangle(const float* x, const int32_t* y, Cell what);

  bool m_wanted = false;
  bool m_wide = false;
  bool m_shown_wide = false;

  /// For each place on the screen, the last picture in which the GTE projected something to it.
  std::vector<uint16_t> m_projected;
  uint16_t m_picture = 1;

  std::array<Cell, COLUMNS * ROWS> m_cells = {};
  Rect m_display = {0, 0, 320, 240};
  /// The picture being drawn, and where the drawing area is in it.
  Rect m_buffer = {0, 0, 320, 240};
  Rect m_area = {0, 0, 320, 240};
  float m_centre = 160.0f;
  float m_view_width = 320.0f; ///< of what [m_centre] is the middle of
  bool m_on_screen = false; ///< the drawing area is part of a picture, not a texture being made
  bool m_window = false;    ///< it is a small part of one
  bool m_window_scene = false; ///< and the 3D scene is drawn there

  uint32_t m_since_flip = 0;  ///< in pictures sent to the screen
  uint32_t m_without = 0;     ///< the same, without much 3D
  uint32_t m_scene_shapes = 0;
  uint32_t m_last_scene_shapes = 0;
  /// How much of a picture was drawn before the scene, in pixels: in the last one, and in this one so far.
  int64_t m_last_behind = 0;
  int64_t m_behind = 0;
  bool m_last_was_scene = false;
  /// The places of the flat shapes drawn after all of the scene (hearts and text): in the last picture, in order, and in this
  /// one so far.
  std::vector<uint64_t> m_on_top;
  std::vector<uint64_t> m_on_top_next;
  bool m_started = false; ///< something was drawn in this picture
  bool m_surrounds = false; ///< the 3D scene reaches the sides of the picture
};

extern WideScene g_wide_scene;
