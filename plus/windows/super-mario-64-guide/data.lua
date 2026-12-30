-- Where each star is. The names of the courses and stars come from the game itself.
-- acts: the stars that can be picked on entering for this one to be there (none: any). cap: the cap it takes.
local D = {}

D.courses = {
  { where = "Main hall, left door", need = 0, stars = {
    { "Take the path up the mountain. Run behind King Bob-omb, grab him and throw him three times.", acts = "1" },
    { "Talk to Koopa the Quick near the start and beat him to the flag on the mountain.", acts = "2" },
    { "The pink Bob-omb opens the cannons. Shoot to the floating island and hit the yellow block.", acts = "23456" },
    { "Eight coins around the field, one of them in the tree on the floating island. The star appears near the start." },
    { "Shoot from the cannon with the Wing Cap on and fly through the five rings of coins in the sky.", cap = "wing" },
    { "Ground-pound the Chain Chomp's post three times. He breaks the gate open." } } },
  { where = "Main hall, right door with a 1", need = 1, stars = {
    { "Climb to the top. When King Whomp falls on his face, ground-pound his back. Three times.", acts = "1" },
    { "Climb the tower that now stands on top of the fortress.", acts = "23456" },
    { "The pink Bob-omb opens the cannon. Shoot to the star that floats over a ledge beside the fortress.", acts = "3456" },
    { "Eight coins on the fortress and the floating platforms. The star appears on the low isle near the start." },
    { "Wake the owl in the tree near the start and let him carry you up. Drop into the cage from above.", acts = "3456" },
    { "Shoot the cannon at the top corner of the brick wall. It breaks, and the star is behind it.", acts = "3456" } } },
  { where = "Main hall, far right door with a 3", need = 3, stars = {
    { "Lure the eel out of the sunken ship and swim in. Open the four chests in order, then climb to the yellow block.", acts = "1" },
    { "Swim close to the eel's hole deep in the wall. When he comes out, touch the star on his tail.", acts = "2" },
    { "Dive to the cave with the falling pillars. Open the chests in this order: back, left, right, front." },
    { "Three coins are on the floating ship, one is up on land and four are in clams under water.", acts = "23456" },
    { "The pink Bob-omb opens the cannon. Shoot to a pole on the cliffs, climb up and hit the yellow block.", acts = "23456" },
    { "Take the Metal Cap and walk along the sea floor into the jet stream.", acts = "23456", cap = "metal" } } },
  { where = "Main hall, left door with a 3", need = 3, stars = {
    { "Drop into the cabin's chimney at the top and slide all the way down. The star is by the exit." },
    { "Carry the baby penguin beside the top cabin down to his mother at the bottom. Mind the drops." },
    { "Go down the chimney again and race the big penguin. Shortcuts don't count.", acts = "23456" },
    { "Eight coins all over the mountain. The star appears by the broken bridge." },
    { "Touch the big snowball at the top, then run down the middle of the path ahead of it to the snowman's head.", acts = "5" },
    { "Go to the far low end of the mountain. Wall-kick up between the walls and cross the ice." } } },
  { where = "Courtyard behind the stairs, inside the big Boo", need = 12, stars = {
    { "Beat the five Boos on the ground floor, then Big Boo in the main hall. They attack when you look away.", acts = "1" },
    { "Take the elevator in the shed outside. Beat the Boos by the merry-go-round, then Big Boo.", acts = "23456" },
    { "In the library upstairs, push in the three books that stick out. A wrong one flies at you, so try another first." },
    { "Eight coins in the rooms of both floors. The star appears upstairs in the main hall." },
    { "Get up to the attic and out on the balcony. Beat Big Boo, then climb to the star on the roof." },
    { "Take the Vanish Cap upstairs and walk through the Boo picture in the attic. Run circles around the giant eye.", cap = "vanish" } } },
  { where = "Basement, the black pool in the far room", key = 1, stars = {
    { "Ground-pound the lake monster's back so its head comes down. Ride it to the island in the middle." },
    { "Ride the checkered platform with its arrow buttons and collect the eight coins around the room." },
    { "By the lake, take the Metal Cap and press the switch under water. Run through the gate while it is open.", cap = "metal" },
    { "In the gas maze, look for the elevator hidden in a side passage. It goes up to the star." },
    { "In the gas maze, find the other way up. Hang from the red mesh (hold A) and cross to the star." },
    { "In the hall with the rolling rocks, wall-kick up at the far end to a high ledge." } } },
  { where = "Basement, the painting of flames", key = 1, stars = {
    { "Knock the Big Bully off his platform into the lava." },
    { "Knock the three small Bullies into the lava. A big one drops in: same again." },
    { "Go around the Bowser puzzle as its pieces move and take all eight coins. The star appears beside it." },
    { "Run on the rolling log to get over to the fenced-in star." },
    { "Jump into the volcano. Climb the ledges and poles to the star near the top." },
    { "Jump into the volcano. Take the elevators up, then the pole and the moving platforms to the star." } } },
  { where = "Basement, the bare wall at the end of the passage", key = 1, stars = {
    { "The vulture carries the star. Jump or fly into him so he drops it.", acts = "1" },
    { "The star is in a hollow high on the side of the pyramid. Climb up outside, or fly." },
    { "Go into the pyramid and climb all the way to the star at the top." },
    { "Stand on top of all four pillars, by Wing Cap or cannon. Drop into the pyramid's open top and punch the hands' eyes." },
    { "Four coins float around the pyramid: fly with the Wing Cap. Four are on the ground.", cap = "wing" },
    { "Inside the pyramid, go to the top, then drop down ledge by ledge through five hidden spots." } } },
  { where = "Basement, behind the door with 30", need = 30, key = 1, stars = {
    { "Swim through the tunnel. Press the purple switch by Bowser's sub and jump up to the star on its deck." },
    { "Open the four chests on the sea floor in order. The one in the middle is last." },
    { "Eight coins high up in the sub's cave. Easiest when the sub has gone: moving poles hang there then." },
    { "In the sub's cave, go through five water rings in a row over the jet stream. With the Metal Cap you can stand in it." },
    { "Follow the manta ray and swim through five of its rings in a row.", acts = "23456" },
    { "In the sub's cave, wear the Vanish and Metal Caps together and walk into the cage on the sea floor.", cap = "metal", cap2 = "vanish" } } },
  { where = "Upstairs, the wall you only see painted in the mirror", key = 2, stars = {
    { "Climb the snowman. Where he blows, walk behind the penguin so you stay on." },
    { "Knock the big Chill Bully off the ice into the water." },
    { "The star is inside the maze of ice blocks. Jump in from above, or wall-kick inside." },
    { "Bounce on a Spindrift by the frozen pond and float up to the high ledge. Hit the yellow block." },
    { "Ride a Koopa shell over the freezing water and collect the eight coins." },
    { "Crawl into the igloo. Take the Vanish Cap and walk through the ice to the star.", cap = "vanish" } } },
  { where = "Upstairs, the painting with the metal spider", key = 2, stars = {
    { "Arrow lifts move while you stand on them. Take them to the yellow block." },
    { "Climb to the very top of the town and hit the yellow block." },
    { "Touch five secrets: push blocks, and look on top of and around the buildings." },
    { "Drop onto the elevator in the cage from high up and ride it to the star before it leaves." },
    { "Set the water high and go through the tunnel to the town. Lower the water there for the eight coins." },
    { "In the town, take the Vanish Cap and hurry up to the caged star.", cap = "vanish" } },
    tip = "The higher you jump into the painting, the higher the water." },
  { where = "Upstairs, the painting of a mountain", key = 2, stars = {
    { "Follow the path all the way up to the peak.", acts = "1" },
    { "Catch the monkey at the peak and let him go: he opens the cage.", acts = "2" },
    { "Eight coins, most of them on the mushrooms at the side of the mountain. The star appears down there." },
    { "One piece of the mountain's wall is a way in, with a slide inside. The star is at its end." },
    { "The star is behind the waterfall, under the bridge near the peak." },
    { "The pink Bob-omb opens the cannon down by the mushrooms. Shoot to the mushroom that stands alone." } } },
  { where = "Upstairs, the hall with two island paintings", key = 2, stars = {
    { "Huge island: walk up to the five Piranha Flowers so they grow, and punch them all." },
    { "Huge island: climb to the peak and hit the yellow block." },
    { "Huge island: beat Koopa the Quick to the flag.", acts = "3" },
    { "Tiny island: touch five little holes in the ground and walls. The star appears on the islet." },
    { "Huge island: go into the cave in the wall and collect the eight coins." },
    { "Tiny island: ground-pound the pool on the peak. Then drop in there on the huge island and stomp Wiggler three times." } },
    tip = "One painting makes you tiny, the other huge. Pipes change it." },
  { where = "Top floor (50 stars), the big clock", need = 50, key = 2, stars = {
    { "The first cage on the way up: ride the turning wheel and jump in." },
    { "Go past the pole above the first cage. The star is behind the two pendulums." },
    { "Ride the clock hand across to the star." },
    { "Climb to the very top and jump off the Thwomp when he goes up." },
    { "Take the pole and the elevator, then jump in between the moving bars." },
    { "Eight coins on the bars near the start. Come in at 12 o'clock so nothing moves." } },
    tip = "Jump in when the big hand is at 12 and everything stands still." },
  { where = "Top floor (50 stars), high in the right wall by the clock", need = 50, key = 2, stars = {
    { "Take the carpet, then the left one where they split. The star is at the front of the ship." },
    { "Take the carpet, then the right one where they split. The star is on the roof of the house." },
    { "Wall-kick around the maze for the eight coins. The star appears at the bottom of it." },
    { "Slide down the pole and go along the swinging platforms to the left." },
    { "Slide down the pole and go straight on. Press the purple switch and run over the triangles while they are flat." },
    { "The pink Bob-omb opens the cannon on the ship. Shoot through the rainbow ring to the far island." } } },
}

-- Course number, bit of its stars; Toad and MIPS stars are course 0.
D.secrets = {
  { c = 19, b = 0, name = "The Princess's Secret Slide", need = 1, "Right door with a 1, up the stairs. Jump into the window, slide down and hit the block." },
  { c = 19, b = 1, name = "Secret Slide in under 21 seconds", need = 1, "The same slide, fast. The star appears at the end." },
  { c = 24, b = 0, name = "The Secret Aquarium", need = 3, "In the room of Jolly Roger Bay, jump into the hole high in the right wall. Eight red coins." },
  { c = 16, b = 0, name = "Bowser in the Dark World", need = 8, "Eight red coins on the way to Bowser. The star appears by the last pipe." },
  { c = 21, b = 0, name = "Tower of the Wing Cap", need = 10, switch = "wing", "Look up into the light in the main hall. Eight red coins, flying." },
  { c = 0, b = 0, name = "Toad in the basement", need = 12, key = 1, "Talk to the Toad near the way into Hazy Maze Cave." },
  { c = 0, b = 3, name = "The yellow rabbit", need = 15, key = 1, "He runs around the basement. Dive to catch him." },
  { c = 20, b = 0, name = "Cavern of the Metal Cap", key = 1, switch = "metal", "Hazy Maze Cave: ride the lake monster to the far doors, jump into the pool. Eight red coins." },
  { c = 22, b = 0, name = "Vanish Cap Under the Moat", key = 1, switch = "vanish", "Pound the two pillars in the flooded basement, then go down the hole in the empty moat. Eight red coins." },
  { c = 17, b = 0, name = "Bowser in the Fire Sea", need = 30, key = 1, "Eight red coins on the way to Bowser. Take them before his pipe." },
  { c = 0, b = 1, name = "Toad upstairs", need = 25, key = 2, "Talk to the Toad in the big room on the upper floor." },
  { c = 0, b = 2, name = "Toad on the top floor", need = 50, key = 2, "Talk to the Toad in the room of the big clock." },
  { c = 0, b = 4, name = "The yellow rabbit, again", need = 50, key = 1, "He is back in the basement, and faster." },
  { c = 23, b = 0, name = "Wing Mario Over the Rainbow", need = 50, key = 2, "Top floor, the hole high in the left wall by the clock. Eight red coins with the Wing Cap." },
  { c = 18, b = 0, name = "Bowser in the Sky", need = 70, key = 2, "Eight red coins on the way to Bowser. The star appears by the last pipe." },
}

D.caps = { wing = { bit = 1, name = "Wing Cap", at = "Tower of the Wing Cap (10 stars)" }, metal = { bit = 2, name = "Metal Cap", at = "the cavern under Hazy Maze Cave" },
  vanish = { bit = 3, name = "Vanish Cap", at = "the hole in the drained moat" } }

return D
