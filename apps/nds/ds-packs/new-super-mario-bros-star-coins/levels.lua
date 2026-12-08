-- New Super Mario Bros. (DS): every course's three Star Coins, and its secrets (secret exits, hidden routes,
-- boss tricks that open another world). Written for this pack from the StrategyWiki walkthrough
-- (strategywiki.org/wiki/New_Super_Mario_Bros., CC BY-SA) and checked against the Super Mario Wiki.
--
-- id: the game's own stage number in the world (Game::stageID): 1-8 numbered courses, 9 A, 10 B, 11 C,
-- 12 Ghost House, 13 Tower, 14 Castle, 21 second Tower, 22 Bowser's Castle.

local L = {}

local function course(world, id, name, coins, secrets)
  L[#L + 1] = { world = world, id = id, name = name, coins = coins, secrets = secrets or {} }
end

-- World 1 ------------------------------------------------------------------------------------------
course(1, 1, "1-1", {
  "Out in the open early on. Hop to it from the nearby pipe (or just run into it as Mega Mario).",
  "Take the pipe just before the checkpoint flag down to an underground room; wall jump up to the coin.",
  "Under a row of brick blocks: Ground Pound through them as Super Mario or bigger.",
})
course(1, 2, "1-2", {
  "Hit the bump in the ground to the left, jump onto the roof and drop into the alcove.",
  "Inside a little brick fort: Ground Pound in through the top, or kick a Koopa shell through.",
  "Under the pipe of the secret route (see Secret exit): reach the ceiling to get there.",
}, {
  { label = "Secret exit", detail = "Tilt the second lever platform all the way left, then run right and jump up above the ceiling. Run along the top to the third Star Coin and a pipe that leads to the red flagpole. It skips 1-3 and opens a red Toad House." },
})
course(1, 3, "1-3", {
  "High in the sky: bounce off a pink mushroom and follow the coin trail upward.",
  "On a tall red mushroom. Reach it from the mushroom next to it, or spin-jump and float over from the first coin.",
  "Between two moving red mushrooms; you can grab it even while both face away.",
})
course(1, 13, "1-Tower", {
  "By a set of moving blocks, guarded by a Dry Bones.",
  "At the first cannon pipe, take the harder path to the right.",
  "Once the first cannon pipe launches you, drift slightly right to a door and go through it.",
}, {
  { label = "Secret exit (needs Shell Mario)", detail = "Bring a Blue Shell (flying ? blocks on the map, or a red Toad House). In the third coin's room, jump into the gap at the top right that never closes; a hidden 1-Up sits behind hidden blocks. As Shell Mario, shell-dash through the blocks under the yellow pipe and the wall hiding a red pipe. The red pipe drops you outside the tower by the red flagpole, opening the World 1 cannon to World 5." },
})
course(1, 4, "1-4", {
  "In a bonus room through a tiny pipe: you must be Mini Mario. Wall jump up to it.",
  "In an underground area through a pipe half blocked by a brick. Hit the ? block for a P-Switch, press it and cross the new platforms.",
  "In a small pocket in the wall: get across the gap quickly as Small Mario.",
})
course(1, 5, "1-5", {
  "Above some bouncy mushrooms: bounce on them to get high enough.",
  "On a narrow red mushroom. Raise the right side of the scale platforms high enough to reach it.",
  "Near the end of the coin heaven, reached through the level's only pipe. Stand on the moving platform to grab it.",
})
course(1, 9, "1-A", {
  "Out in the open, just after the big bubbles.",
  "In an above-water room reached through a pipe.",
  "Between two horizontal walls near the end. Easiest as Small Mario.",
})
course(1, 14, "1-Castle", {
  "Between two spiked ceilings: wall jump up to it.",
  "Hanging over the lava: wait for a small stone platform to rise out of the lava.",
  "In a secret room through a pipe: jump from the middle of the last tightrope to climb up into it.",
})

-- World 2 ------------------------------------------------------------------------------------------
course(2, 1, "2-1", {
  "In the air by the third Pokey: time a jump over it to grab the coin.",
  "Over the quicksand, under a Pokey riding a moving platform. Get it before the platform sinks.",
  "On a platform over a bottomless pit; moving platforms can carry a Pokey onto it.",
})
course(2, 2, "2-2", {
  "High in the sky past the second set of platforms with red Koopas. Needs Lakitu's cloud.",
  "In a small valley: Ground Pound through the brick blocks.",
  "In a coin heaven through a yellow pipe high in the sky, right above two pipes side by side. Needs Lakitu's cloud.",
})
course(2, 3, "2-3", {
  "Near the start: at the first split, wall jump up into the chamber holding it.",
  "In the section with many flippers; work your way around them.",
  "In the big room at the end: go left and up the shaft, take the right branch and leap right.",
}, {
  { label = "Secret exit", detail = "In the room that floods, swim up fast after pressing the switch: a second switch hangs from the ceiling, only there while the first is on. Press it to flood the room higher, swim up to a hallway, and follow it to the red flagpole. It opens the path to 2-A." },
})
course(2, 9, "2-A", {
  "Above the water, a little right of the first red Koopa.",
  "Floating under a platform near the end: jump from a Spin Block and drift slowly onto it.",
  "Right in the path down to the red flagpole.",
}, {
  { label = "Secret exit", detail = "Above the green pipe leaving the oasis is an alcove with a yellow pipe. Jump from the last Spin Block, drift right onto a red Paratroopa and bounce up into the yellow pipe. Take the red pipe inside down to the red flagpole (jump right of two blocks to hit two hidden blocks and reach the top). It opens the World 2 cannon to World 5." },
})
course(2, 4, "2-4", {
  "In a small alcove above a green pipe with a Piranha Plant: wall jump up.",
  "After leaving the underwater cave, ignore the switch and run left.",
  "Between the two layers of blocks where the Hammer Bros. fight.",
}, {
  { label = "Secret exit (needs Mini Mario)", detail = "Go down to the underground lake. As Mini Mario, run across the water and through a gap at the lake's left edge to a tiny pipe that leads to the red flagpole. The long path from it skips to 2-6 and passes a red Toad House." },
})
course(2, 13, "2-Tower", {
  "On the side path with N-shaped block structures: wall jump up the first one, jump off its peak and land on top.",
  "In the bottom right corner, beside the last spinning wheel before the pipe.",
  "Top left of the room with rotating blocks: wall jump between the wall and the red pipe to hit a switch that makes platforms appear.",
})
course(2, 5, "2-5", {
  "In the air between two Blockhoppers: jump off one as it hops to get the boost.",
  "Near the second Fire Snake, jump into the middle of a block group to reveal a P-Switch; land a Blockhopper on it and cross the blocks to the left.",
  "Near the Boomerang Bro., drop into the quicksand and jump to the grey blocks; go down them into a cave. It sits in the middle; a Blockhopper helps.",
})
course(2, 6, "2-6", {
  "Hanging in the open just after the green pipe.",
  "High up near the top of the screen; Piranha Plants may wait on the top platform.",
  "In the air near the end of the section with the vertical moving platforms.",
})
course(2, 14, "2-Castle", {
  "Near the end of the indoor section: wall jump up and drop into the gap; mind the Spiked Ball.",
  "On a ledge early outdoors: bounce off a Bullet Bill to get the height.",
  "In plain sight outdoors among Spiked Balls: you need to be Mini Mario to reach it.",
}, {
  { label = "Secret route to World 4 (needs Mini Mario)", detail = "Beat Mummipokey while you are Mini Mario (Ground Pound it, since Mini Mario jumps weakly). You can hit it normally first and switch to a Mini Mushroom for the last hit. It unlocks the path to World 4." },
})

-- World 3 ------------------------------------------------------------------------------------------
course(3, 1, "3-1", {
  "Where the Cheep Chomp first shows up, take the green pipe between a red and a green water-spouting pipe to a small room.",
  "In plain view between two water-spouting pipes, but the Cheep Chomp makes it risky.",
  "Boxed in by blocks just past the P-Switch: hitting the P-Switch is the safe way in.",
})
course(3, 9, "3-A", {
  "Surrounded by blocks: you need a Skeeter to break them.",
  "In the air: a dashing jump barely makes it, or use a Koopa or Skeeter for a boost.",
  "Past a horizontal pipe, enter the first of two ceiling pipes. As Mini Mario, run across the water and jump in the middle of the bonus room.",
})
course(3, 2, "3-2", {
  "In a bonus room through a pipe just after the checkpoint: time a jump from the moving mushroom.",
  "On a high ledge reached with the second set of scale platforms.",
  "In the air over the last big pit; the moving mushroom makes it tricky.",
}, {
  { label = "Secret exit", detail = "From the first erratic mushroom over the wide pit, take the green pipe on the right to a secret room with a P-Switch and a Spin Block. Then take the right pipe to the flagpole area and hop across the tilting platforms to the red flagpole. It opens 3-B, a shortcut across the world." },
})
course(3, 10, "3-B", {
  "You can't reach it at first: go down the first red pipe you see, head left in the secret area and take the red pipe up.",
  "Left of the checkpoint, wall jump up the gap between two pipes to a ledge held up by a small pipe.",
  "In the open near the flagpole, with Piranha Plants placed to catch you.",
})
course(3, 11, "3-C", {
  "On a platform under a tall bridge: ride the falling platforms down to it.",
  "Underwater: dodge the Spike Bass and wall jump up the two stone platforms around it.",
  "After the P-Switch, follow the coin trail to a red pipe, enter, and drop from the platform you come out on.",
})
course(3, 13, "3-Tower", {
  "From the first cannon pipe, fall to the lowest fence, climb left, then up the next fence.",
  "After the first fence flip, go left around the Amps, flip again, then up through a room, left, and up another; it's in front of a fence.",
  "In the first section take the rightmost door. Hit the red switch and hurry up to the door: the coin is right beside it.",
})
course(3, 3, "3-3", {
  "Sink down at the first gap in the floor; one Blooper guards it.",
  "Past the red ring, go through the second pipe from the left and swim to the bottom right of the next area.",
  "Fall through the gap below the exit pipe the sign points at, then swim up fast before the Bloopers close in.",
})
course(3, 12, "3-Ghost House", {
  "Behind the door beside the second P-Switch: bounce off a Splunkin to reach it.",
  "After the second P-Switch, climb the staircase, jump to the other staircase and go to its top.",
  "Needs Shell Mario: just before the exit door, shell-dash right to break the wall blocks hiding it.",
}, {
  { label = "Secret exit", detail = "The third P-Switch reveals a second hidden door. Press it, run up the first stairs, jump the gap and drop down the left stairs; the hidden door is right of the second P-Switch. Outside, wall jump off the left blocks onto the block platform and jump to the red flagpole. It opens the World 3 cannon to World 6." },
})
course(3, 14, "3-Castle", {
  "In a small pocket next to a Skewer: be careful grabbing it.",
  "After the donut lift, grab the rope, swing left to the ceiling and go left to the coin you saw earlier.",
  "Past a small gap right of the double doors, guarded by one last Skewer. Time your jumps to the ledge.",
})

-- World 4 ------------------------------------------------------------------------------------------
course(4, 1, "4-1", {
  "In the open above two Scuttlebugs: bounce off one.",
  "In mid-air during the Dorrie ride: stand on the bricks ahead and jump as Dorrie passes under.",
  "In a wide valley over poison water, guarded by Scuttlebugs. Beat them and cross the donut lifts.",
}, {
  { label = "Secret exit", detail = "During the Dorrie ride, stand in the middle of the longest row of brick blocks and jump up to sprout a vine. It leads to a pipe in the jungle canopy; past the Scuttlebugs is the red flagpole. It skips two courses to 4-Tower, with a green Toad House on the way." },
})
course(4, 2, "4-2", {
  "High in the air: wall jump off the stone wall on the left.",
  "Shortly after the first: tilt the purple mushroom platform right and grab it before jumping off.",
  "On a big stone platform with a lone brick block, hit the brick from below for a vine. Up top, hit the block there for a second vine up to the coin.",
})
course(4, 3, "4-3", {
  "In a crevice just after the first Mega Unagi; grab it before the scrolling screen crushes you.",
  "After the checkpoint, between two Unagis: sink carefully between them.",
  "After hitting a P-Switch, take the rightmost pipe nearby to a secret room and circle counterclockwise around the center block.",
})
course(4, 13, "4-Tower", {
  "Stay on the back side of the fence: past the first moving stone block in the rising lava, go left; it's behind the fence.",
  "Keep to the right of the screen and jump from the lower fence between the Amps.",
  "On the right, among the sideways-moving stone blocks, at a vertical dead end. Duck on a nearby block to get out.",
})
course(4, 9, "4-A", {
  "Visible in the air: jump off the nearby Paratroopa onto the rotating platform.",
  "Jump off another Paratroopa to a vine, swing up to a pipe into a cave, and press the P-Switch on the block structure.",
  "Near the exit pipe are three pipes side by side: go down the first one.",
})
course(4, 4, "4-4", {
  "In a crevice guarded by a lone Wiggler: clear it with a Koopa shell or dodge its charge, wall jumping in and out.",
  "After the first beanstalk, go left to a pit with a Wiggler. Jump in the gap left of a pair of blocks to hit a hidden beanstalk and climb it.",
  "Floating by a bottomless pit: slide down the wall on its left and wall jump off as you touch it, or throw a shell at it from the pipes to the right.",
})
course(4, 12, "4-Ghost House", {
  "Through the first door, hit the switch and stand on a falling block; ride it back up to another area and go right.",
  "Through the one-way door, go left and hit the red switch. Wall jump up the two block columns to the ceiling.",
  "Needs Mini Mario: in the same area, hit the red switch, climb onto the entrance pipe, wall jump onto the platform to the right and keep wall jumping up past the door.",
}, {
  { label = "Secret exit (needs Mini Mario)", detail = "After the second red switch, hop on top of the pipe blocked by red blocks, wall jump right to a ledge and jump into the gap above into another room. Skip the door, wall jump as Mini Mario for the last coin, then drop back down and take the door to the red flagpole. It opens the World 4 cannon to World 7." },
})
course(4, 5, "4-5", {
  "Walled in by solid blocks by the ground: let a Bob-omb blow them up.",
  "In a compartment above a bridge: knock a Bob-omb down to blow it open, then jump up.",
  "Beside a Bob-omb pipe is a blocked pipe: blow the blockage open, then use the Bob-ombs inside to clear the way.",
})
course(4, 6, "4-6", {
  "On the second island Dorrie passes; you can get it on foot.",
  "After the checkpoint, next to a P-Switch: press it to turn the blocks around it into coins.",
  "Hit the red switch on the ceiling as you pass, then hop to the pipe with two red blocks beside it and go right in the bonus room.",
})
course(4, 14, "4-Castle", {
  "On the last swing platform before the Thwomp corridor, wait for it to swing right and jump to the stone ledge.",
  "Let the first Super Thwomp smash the blocks under it, then drop into the gap.",
  "Under a swinging platform in the second half: when the swing tilts all the way, hop onto the thin platform under the coin.",
})

-- World 5 ------------------------------------------------------------------------------------------
course(5, 1, "5-1", {
  "Above a tree branch: stand on the nearest block to the right and jump up.",
  "Above deep snow: bounce off a Paratroopa, or catch the flying block as it comes by.",
  "Beat the Snow Spike near it, then jump from where it stood.",
})
course(5, 2, "5-2", {
  "Above some blocks in the section full of Piranha Plant pipes: break the blocks and jump up.",
  "Easiest after the third: carry the spring from under coin 3 left to a yellow pipe, spring into it, then go right in the bonus room and jump.",
  "By the checkpoint, a spring sits under a visible coin: bounce up to it, watching for Spike Tops.",
}, {
  { label = "Secret exit", detail = "After a Swooper, find a brick formation with four coins in a row above it. Go right and stand on the ice block: a Piranha Plant pipe hangs from the ceiling above. When the plant is away, jump up into the pipe to reach the red flagpole. It opens a pipe on the map that skips the tower to 5-3." },
})
course(5, 9, "5-A", {
  "Under a cliff ledge: wait for the mushroom below to grow, grab it, then hit the red switch to go back up.",
  "Hit the first block past coin 1 for a vine to a bonus area, then launch from its Spin Block.",
  "On the second-to-last mushroom before the flagpole: wait for the two mushrooms above to shrink, then drop down.",
})
course(5, 13, "5-Tower", {
  "Soon after the start, on the right half of the screen: follow the coin trail to time a jump over the first spike ball.",
  "Halfway up the tower, near the middle of the screen.",
  "Once the giant spiked ball appears, keep right: it sits on two blocks stuck to the right wall.",
})
course(5, 3, "5-3", {
  "After sliding down the mountain, jump onto the ice block formation coming toward you; it's to their right.",
  "At the split, take the lower path with the Snailicorns. Bricks close it in, so slide in as Super Mario or bigger (or take the top path and backtrack).",
  "Where the paths join, a shaft runs up between two ice walls; it's in a small cave inside. Wall jump up.",
})
course(5, 12, "5-Ghost House", {
  "Lure the third Broozer under its platform to smash the wall; once it drops down, let it break the block wall below, then wall jump up the shaft.",
  "Through the first door: wall jump up the blocks before the Broozers wreck them and grab it at the top of the room.",
  "On the secret-exit route: ride the lift, hug the right wall when it shoots up, and slip into an opening in the right wall near the top.",
}, {
  { label = "Secret exit", detail = "At the foot of a steep staircase are three coin blocks. Jump to bump three hidden blocks above them, stand on the middle one and (as big Mario, duck-)jump to hit one more hidden block: a vine. Climb to a door walled in by blocks and let the Broozer break them while you stay on the vine. Ride the lift inside, keep right, climb from the lone block at the top, and go left through a door to the red flagpole. It opens the World 5 cannon to World 8." },
})
course(5, 10, "5-B", {
  "Under an L-shaped ice formation; go right and come back left for the safe approach.",
  "Jump onto the ice ceiling above the Koopa section, press the P-Switch, cross fast and head left in time.",
  "At the bottom of a jagged slope guarded by a Snailicorn: push it back slowly, or knock it out with a Koopa shell.",
}, {
  { label = "Secret exit (needs Shell Mario)", detail = "Near the end, an opening with two hint coins can be wall jumped. Keep going up over the ceiling, then left, and shell-dash through two bricks into a narrow tunnel. The pipe at its end leads to the red flagpole, right outside 5-Castle." },
})
course(5, 11, "5-C", {
  "Inside a rectangle of blocks with coin blocks beside and above: let the Broozer smash the bottom blocks.",
  "Over a pit in a small cave: throw a Buzzy Beetle shell into it.",
  "Past the checkpoint gap, break the ceiling block above the rightmost of four blocks, then hit that block for a vine high above the flagpole. Go right, press the P-Switch and lure the Broozer left to free the coin.",
})
course(5, 4, "5-4", {
  "Ride the rising mushroom on the left, then make a running jump to it.",
  "As Mini Mario go straight right after coin 1; otherwise loop around the lower path and use the rising mushroom on the right (or throw a shell if it scrolls away).",
  "Next to a rising mushroom: hop slightly right on it, then jump right.",
})
course(5, 14, "5-Castle", {
  "On top of a stone pillar; a Piranha Plant pops up if you're slow.",
  "On a high ledge: wait for a spring on the conveyor belts and launch from it.",
  "After the Super Piranha Plant, a lone block has a gap in the ceiling above it. Go through onto the ceiling, right until you drop down a shaft, then left along the conveyor.",
}, {
  { label = "Secret route to World 7 (needs Mini Mario)", detail = "Beat Petey Piranha as Mini Mario with Ground Pounds. With a Mini Mushroom in reserve you can damage him normally first and switch for the last hit. It unlocks the path to World 7." },
})

-- World 6 ------------------------------------------------------------------------------------------
course(6, 1, "6-1", {
  "After the third pair of Bullet Bill Blasters, take the ledge on the right and wall jump up along the high coins.",
  "Above and left of the checkpoint flag is a cave: jump up onto its ledge.",
  "Hang from the low part of the narrow cliff path; watch for Bullet Bills from the left.",
})
course(6, 9, "6-A", {
  "Jump into the first Tweester to be thrown up high, then float right.",
  "Sink into the higher quicksand fall in the first half for a hidden underground area; wall jump up to it.",
  "Take the first red pipe to a cave with a Super Piranha Plant and jump over it.",
})
course(6, 2, "6-2", {
  "Swim around the first palm tree to hit a hidden vine block. On the floating stones, hit the block for a P-Switch and hurry over the bricks before the flying ? blocks turn into coins.",
  "Take the tall cannon pipe with one block attached, over a pit into a low cave, and swim up at high tide.",
  "Under three wooden bridges guarded by Spinies; a Star from nearby blocks makes it easy.",
})
course(6, 13, "6-Tower", {
  "At the fourth Skewer, go all the way left; duck in the dent below the coin to dodge it.",
  "Off the main path on the way to the second door; mind the Skewers.",
  "Needs Mini Mario: outside the boss door, jump from the Dry Bones' ledge to the right wall, wall jump higher and take the pipe up. Time the Skewers to the middle platform, the coin, and back.",
})
course(6, 3, "6-3", {
  "Hit the first bouncing block to stop it, ride it and jump up.",
  "After the first poison lake, go down the third pipe from the left into a cave.",
  "After the second poison lake, stop the rotating block, run-jump over the green pipe into a small nook and wall jump out.",
})
course(6, 4, "6-4", {
  "Wall jump up the gap past the first Firebar and keep climbing.",
  "From the checkpoint flag, run and jump to the platforms on the left to a ledge.",
  "On the narrow ledges, jump up to a ledge with a pipe; on the other side dodge the Firebars and go right.",
})
course(6, 21, "6-Tower 2", {
  "Partway up, cross the conveyor belts between the spikes heading right.",
  "As Super Mario or bigger, crouch on the conveyor under the Spike Top platform, ride into the bricks, stand up to break them and jump up.",
  "Grab the rope near the boss door and climb right until you touch it.",
})
course(6, 5, "6-5", {
  "Out in the open near a red ring: just swim to it.",
  "Take the yellow pipe in the ceiling to a cave; watch for Deep Cheeps.",
  "In the last whirlpool, let it pull you in at the brick edges into a secret area.",
})
course(6, 10, "6-B", {
  "Hanging over a bottomless pit: kick a nearby Koopa shell into the pit to collect it.",
  "After the cannon pipe up to the Piranha Plant mountain, bounce off the Paratroopa on your left.",
  "At the pair of ropes, swing to the ice blocks on the right and crouch-slide through the gap (unless you're small).",
})
course(6, 6, "6-6", {
  "Drop left of coin 2's platform. Use the Spin Block to climb the block pillar, drill down onto a P-Switch, and grab it when the wall turns to coins.",
  "After the third Spin Block, land left on the platform with a Chain Chomp: it's on the Chomp's post.",
  "Ground Pound the blocks left of the ceiling P-Switch onto a Spin Block, launch up, bump the Paratroopa into the P-Switch, take the opened pipe, then jump from the Spin Block and hug the left wall.",
})
course(6, 14, "6-Castle", {
  "Floating just above the lava: collect it with a Koopa shell.",
  "Ride the moving stone platforms to a small alcove.",
  "On the three-block platform beside the colliding stones, leap over the blocks onto the ceiling and run right.",
})

-- World 7 ------------------------------------------------------------------------------------------
course(7, 1, "7-1", {
  "Between the two tracks of the second moving platform: wait until it drops to the lower track.",
  "Past a wall of big blocks, ride the flying ? block to a pipe; in the bonus room, use the ropes.",
  "After the checkpoint, ride the platform on the top track and jump as you pass it.",
})
course(7, 12, "7-Ghost House", {
  "Take the top door from the first room and Ground Pound into the goo.",
  "Take the left door from the first room and jump from a crest of the wavy goo.",
  "After the P-Switch, run right, climb the brick steps to the ceiling and run to the end.",
}, {
  { label = "Secret exit", detail = "After hitting the P-Switch, run left instead. One brick block shimmers: it's a disguised ? block. Hit it for a vine, climb on before the bricks change back, and go up to an alcove with a door to the red flagpole. It skips two courses to 7-Tower and opens a green Toad House." },
})
course(7, 2, "7-2", {
  "Break the bricks around it near the start of the lift ride.",
  "Take a shell from a Paratroopa and throw it onto the brick floor to the left; it collects the coin.",
  "Near the exit pipe, ease in among the swarm of Paratroopas.",
})
course(7, 3, "7-3", {
  "Above a brick platform guarded by a Boomerang Bro.",
  "On a high platform: hop off a Paratroopa, or ride the wave from the Mega Wiggler.",
  "In the flagpole area, Ground Pound the leftmost brick for a vine, Ground Pound another block, then climb down the vine.",
})
course(7, 13, "7-Tower", {
  "In a pit: wait for the stone block above to pull back into the wall before dropping in.",
  "Cross the stone blocks over spikes into an alcove.",
  "Near the boss door, find an opening in the moving stone blocks; it's left of the door.",
})
course(7, 4, "7-4", {
  "Go right to the wall and launch from the Spin Block; it's above a mushroom.",
  "Jump from the Spin Block right of coin 1, then bounce on the pink mushroom above to a higher platform.",
  "After bouncing off the tallest pink mushroom, float right: it's in your path.",
}, {
  { label = "Secret exit (needs Mini Mario)", detail = "After the tallest pink mushroom, land on a flying block by a wall on the left. Jump into the narrow alcove, loop over the wall above it and drop into a small valley with a tiny pipe to the red flagpole. It skips to 7-Castle and opens a green Toad House." },
})
course(7, 5, "7-5", {
  "Above a brick walkway: bounce off a Bullet Bill to break the bricks, or blow a gap with a Bob-omb.",
  "A tiny pipe is sealed by one block: blow it open with a Bob-omb and go in. Hit the block on the right for a Mega Mushroom, then go left and smash the pipe above the coin.",
  "Between two Bullet Bill Blasters.",
}, {
  { label = "Secret exit", detail = "Before the Banzai Bill Blaster, a hill of brown blocks hides a pipe in the ground. One Bob-omb isn't enough: use two (one set right of the rotating Bill Blasters) or a Mega Mushroom. Take the pipe into a cave, go right and up the right pipe to the red flagpole. It opens 7-A." },
})
course(7, 6, "7-6", {
  "Hovering just before the pipe to the red flagpole: jump from the moving mushroom.",
  "In an alcove soon after the checkpoint, guarded by two Paratroopas.",
  "After the checkpoint, take the only yellow pipe; bounce off the three Paratroopas to a mushroom under a pipe and go in.",
}, {
  { label = "Secret exit", detail = "After the checkpoint, break the middle block of the top brick platform, then hit the middle block of the bottom one from below for a vine. Climb to a bonus area, ride the mushroom right, and take the pipe above a thin platform to the red flagpole. It opens 7-7." },
})
course(7, 9, "7-A", {
  "Through a sideways pipe at the very bottom of the maze: jump right of the red block platform to reveal hidden blocks up to it.",
  "On the maze's second level, use the cannon pipe on the right wall, cling to the wall and jump into the pipe as you pass under it.",
  "Needs Mini Mario: on the level where you got the Mini Mushroom, go left, wall jump up the thin gap between two pipes and take the tiny pipe.",
})
course(7, 7, "7-7", {
  "At the end of the first rotating platform's track.",
  "After the platform with the erratic track, get on a donut lift, let it fall and jump as soon as you have the coin.",
  "Floating up and left of the donut lift pyramid after the checkpoint.",
})
course(7, 14, "7-Castle", {
  "Above the first spikes: jump up when the Snake Blocks come near.",
  "On the block the last Ball 'n' Chain circles.",
  "Just off the edge of the last platform: drop with the Snake Blocks, then jump onto the platform.",
})

-- World 8 ------------------------------------------------------------------------------------------
course(8, 1, "8-1", {
  "Hit the higher of two brown blocks for a spring, ride the swing to the brown platform and launch from the spring.",
  "High above a hill with four Blasters and a Boo: bounce off Bullet Bills for height.",
  "On a small platform left of the Banzai Bill Blaster; dropping in is easy, wall jumping out is not.",
})
course(8, 2, "8-2", {
  "In the brick cave, Ground Pound under the power-up block; breaking the last wall drops you onto it.",
  "In the room after the checkpoint, hit the switch, swim to the top and bounce off a Skeeter.",
  "In the second-to-last room with extending blocks, raise the water and swim up the right side.",
})
course(8, 13, "8-Tower", {
  "After jumping from the second moving platform to the fixed one, drop back to the moving one on the left and leap to the left ledge.",
  "Ride the moving stone block under the Spike Top platform and duck through the gap.",
  "At the boss door, bounce off a Dry Bones to the blocks above, ride a passing ? block to the fixed blocks and jump to it.",
})
course(8, 3, "8-3", {
  "During the Mega Unagi chase, after the P-Switch, swim low: top right corner of a reef.",
  "After coin 1, swim to the top and break the bricks covering it.",
  "Near the end, turn around past a wall and sink below the bricks.",
})
course(8, 4, "8-4", {
  "Near the checkpoint, bounce off a Scuttlebug to the ledge.",
  "Above a set of stone platforms over the abyss.",
  "Needs Mini Mario: a tiny pipe near the end leads to a bonus room. Hit the block for a Star, run right, hit the block again to keep it going and cross the thin walkway.",
})
course(8, 14, "8-Castle", {
  "After two wooden platforms over lava, hit the red switch above a Dry Bones and ride the new platform on the top track left to it.",
  "On the stone platform with the N-shaped track, hit the switch block, ride to the right, and stay on until it falls and carries you left to it.",
  "The last platform before the checkpoint must be at its lowest: then a platform appears on the track under the double doors. Ride it to a hidden room and jump to it from a rotating platform.",
})
course(8, 5, "8-5", {
  "On a shaky platform by the lava; watch for a Podoboo as you drop to it.",
  "Between two hanging platforms over the lava sea: throw a Koopa shell at it.",
  "At the end of the collapsing platforms, dash-jump to a high platform and jump on at once to catch it in mid-air.",
})
course(8, 6, "8-6", {
  "Take the first cannon pipe over the left ledge and wrap around to the right side of the screen.",
  "Boxed in by blocks: launch from the Spin Block, fly over it and drill down onto it.",
  "Right of the cannon pipe: keep to the right of the screen or wrap around.",
})
course(8, 7, "8-7", {
  "Under the first Sledge Bro.: drop down to the right and run left over the blocks.",
  "In the open beside a Boomerang Bro.: beat him and take it.",
  "Under the second Sledge Bro.: Ground Pound through the first layer of bricks.",
})
course(8, 8, "8-8", {
  "On a ledge above the start: jump from the bricks on the right and run left.",
  "Needs Mini Mario: past the checkpoint, let falling debris break the second gap from the left and take the tiny pipe into a maze. It's in the middle.",
  "Boxed in by blocks: let falling debris break the middle ones.",
})
course(8, 21, "8-Tower 2", {
  "In a gap in the ceiling during the spiked section: jump up to it from a Snake Block.",
  "In the Firebar section after the checkpoint, jump from the Snake Blocks into the tunnel above and run right past the Firebars.",
  "In the opening the third spiked ball rolled out of; hurry back to the Snake Blocks.",
})
course(8, 22, "Bowser's Castle", {
  "In the room of Thwomps: before flipping the room, get on the ceiling left of the highest Thwomp and run left (or after the flip, drop down on the left past the leftmost Thwomp).",
  "In the rocket engine room, flip the room and hit the leftmost brick for a switch that makes a platform next door. Past the Thwomp room, use it to reach the door in the wide spike pit: the coin is inside.",
  "By the boss doors, Ground Pound the bricks over it, run left, drop to its platform and duck-slide through the gap.",
})

return L
