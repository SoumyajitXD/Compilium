import os
import sys

BASE_DIR = os.environ.get(
    "COMPILIUM_SCENARIO_DIR",
    os.path.join(
        os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
        "run-benchmark-singleplayer",
        "saves",
        "CompiliumBenchmark",
        "datapacks",
        "compilium-benchmark",
        "data",
        "compilium",
        "functions",
    ),
)
os.makedirs(BASE_DIR, exist_ok=True)

def generate_normal():
    lines = [
        "scoreboard players set $scene compilium_setup 1",
        "fill -24 63 8 24 63 58 smooth_stone",
        "fill -24 64 8 24 70 58 air",
        "fill 80 64 15 105 75 55 air",
        "kill @e[type=!player]",
        "tp @a 0.5 64 0.5 0 0",
        "gamemode creative @a",
        "fill -12 64 42 12 66 44 chest",
        "fill -12 64 47 12 66 49 barrel",
        "fill -12 64 52 12 66 54 white_banner",
    ]
    for x in range(-10, 11, 2):
        lines.append(f"summon armor_stand {x + 0.5} 64 20.5 {{NoGravity:1b,Silent:1b}}")
        lines.append(f"summon armor_stand {x + 0.5} 64 24.5 {{NoGravity:1b,Silent:1b}}")
    
    with open(os.path.join(BASE_DIR, "setup.mcfunction"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    with open(os.path.join(BASE_DIR, "particle_tick.mcfunction"), "w", encoding="utf-8") as f:
        f.write("# No continuous particles in normal scenario\n")
    print("Generated normal scenario.")

def generate_entity_dense():
    lines = [
        "scoreboard players set $scene compilium_setup 1",
        "fill -24 63 8 24 63 58 smooth_stone",
        "fill -24 64 8 24 70 58 air",
        "kill @e[type=!player]",
        "tp @a 0.5 64 0.5 0 0",
        "gamemode creative @a",
        "fill 80 68 20 100 68 50 stone",
        "fill 80 73 20 100 73 50 stone",
        "fill 5 64 30 10 64 40 stone",
    ]
    # 10 nearby cows (distance ~5-10 blocks) -> ACCEPT
    for i in range(10):
        lines.append(f'summon cow 7 65 {32 + i} {{NoAI:1b,PersistenceRequired:1b,Tags:["benchmark_nearby"]}}')
    # 10 nearby villagers -> FAIL-OPEN
    for i in range(10):
        lines.append(f'summon villager 8 65 {32 + i} {{NoAI:1b,PersistenceRequired:1b,Tags:["benchmark_failopen"]}}')
    
    # 600 distant eligible mobs (cows, sheep, pigs, chickens, rabbits at distance 80-100 blocks > 64) -> REJECT
    mob_types = ['cow', 'sheep', 'pig', 'chicken', 'rabbit']
    idx = 0
    for x in range(82, 100, 2):
        for z in range(22, 50, 2):
            for dy in range(4):
                mtype = mob_types[idx % len(mob_types)]
                lines.append(f'summon {mtype} {x} {69 + dy} {z} {{NoAI:1b,PersistenceRequired:1b,Tags:["benchmark_distant"]}}')
                idx += 1
                if idx >= 600:
                    break
            if idx >= 600:
                break
        if idx >= 600:
            break

    # 20 distant non-allowlisted entities (zombies) -> FAIL-OPEN
    for i in range(20):
        lines.append(f'summon zombie 90 69 {25 + i} {{NoAI:1b,PersistenceRequired:1b,Tags:["benchmark_distant_failopen"]}}')

    with open(os.path.join(BASE_DIR, "setup.mcfunction"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    with open(os.path.join(BASE_DIR, "particle_tick.mcfunction"), "w", encoding="utf-8") as f:
        f.write("# No continuous particles in entity scenario\n")
    print(f"Generated entity-dense scenario with {idx} distant eligible mobs, 10 nearby, 30 fail-open.")

def generate_block_entity_dense():
    lines = [
        "scoreboard players set $scene compilium_setup 1",
        "fill -24 63 8 24 63 58 smooth_stone",
        "fill -24 64 8 24 70 58 air",
        "kill @e[type=!player]",
        "tp @a 0.5 64 0.5 0 0",
        "gamemode creative @a",
        # Clear existing distant area
        "fill 80 64 15 105 75 55 air",
        # 10 nearby chests (distance ~5-10 blocks) -> ACCEPT
        "fill 6 64 32 6 64 41 chest",
        # 800 distant chests at x=82..102, z=20..50, y=65..66 (distance ~85-105 blocks > 64) -> REJECT
        "fill 82 65 20 102 65 40 chest",
        "fill 82 66 20 102 66 40 chest",
        # Distant non-allowlisted / beacons -> FAIL-OPEN
        "fill 82 67 20 86 67 24 beacon",
    ]
    with open(os.path.join(BASE_DIR, "setup.mcfunction"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    with open(os.path.join(BASE_DIR, "particle_tick.mcfunction"), "w", encoding="utf-8") as f:
        f.write("# No continuous particles in block-entity scenario\n")
    print("Generated block-entity-dense scenario with ~882 distant chests, 10 nearby chests, 25 beacons.")

def generate_particle_pressure(level="moderate"):
    lines = [
        "scoreboard players set $scene compilium_setup 1",
        "fill -24 63 8 24 63 58 smooth_stone",
        "fill -24 64 8 24 70 58 air",
        "kill @e[type=!player]",
        "tp @a 0.5 64 0.5 0 0",
        "gamemode creative @a",
        "fill 80 64 15 105 75 55 air",
    ]
    with open(os.path.join(BASE_DIR, "setup.mcfunction"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    particles_per_command = {"light": 20, "moderate": 100, "heavy": 500, "pathological": 2000}[level]
    # The same five known cosmetic types are used at every pressure. Nearby and
    # gameplay-significant particles remain in every level to verify fail-open.
    tick_lines = [
        # Distant cosmetic particles (> 24 blocks)
        f"particle ash 35 65 35 5 5 5 0 {particles_per_command} normal",
        f"particle white_ash 35 65 35 5 5 5 0 {particles_per_command} normal",
        f"particle crimson_spore 35 65 35 5 5 5 0 {particles_per_command} normal",
        f"particle warped_spore 35 65 35 5 5 5 0 {particles_per_command} normal",
        f"particle mycelium 35 65 35 5 5 5 0 {particles_per_command} normal",
        # Nearby cosmetic particles (< 24 blocks) -> ACCEPT
        "particle ash 3 65 35 1 1 1 0 10 normal",
        # Gameplay-relevant / non-cosmetic particles -> FAIL-OPEN
        "particle heart 35 65 35 2 2 2 0 20 normal",
        "particle damage_indicator 35 65 35 2 2 2 0 20 normal",
    ]
    with open(os.path.join(BASE_DIR, "particle_tick.mcfunction"), "w", encoding="utf-8") as f:
        f.write("\n".join(tick_lines) + "\n")
    print(f"Generated {level} particle-pressure scenario ({particles_per_command} requested per cosmetic command).")

if __name__ == "__main__":
    if len(sys.argv) > 1:
        mode = sys.argv[1]
        if mode == "normal":
            generate_normal()
        elif mode == "entity":
            generate_entity_dense()
        elif mode == "block_entity":
            generate_block_entity_dense()
        elif mode == "particle":
            generate_particle_pressure()
        elif mode.startswith("particle_") and mode.removeprefix("particle_") in {"light", "moderate", "heavy", "pathological"}:
            generate_particle_pressure(mode.removeprefix("particle_"))
        else:
            print("Unknown mode:", mode)
    else:
        generate_normal()
