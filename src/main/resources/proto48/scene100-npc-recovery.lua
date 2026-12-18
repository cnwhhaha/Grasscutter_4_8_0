-- Reconstructed sandbox display rules, not the missing original scene block/group scripts.
-- Source: DimbreathBot/AnimeGameData commit 411376ae92931a04d41ae5a9386d45c0d2deb8a8
-- BinOutput/Scene/SceneNpcBorn/scene100_npcborn.json
-- SHA256: 9d35120de3ba666a16c80134e6ef6a31d4619d44404a4efb92e3dec579a2327c
-- born ID, NPC ID, group ID and suite are exact source values. Positions stay in the resource.
local records = {
    [1] = { npc = 21442, group = 610001020, suite = 1 },
    [2] = { npc = 21625, group = 610003013, suite = 1 },
    [3] = { npc = 21626, group = 610003013, suite = 1 },
    [4] = { npc = 21641, group = 610008022, suite = 1 },
    [5] = { npc = 21642, group = 610008022, suite = 1 },
    [6] = { npc = 21643, group = 610008022, suite = 1 },
    [7] = { npc = 21640, group = 610008139, suite = 2 },
    [8] = { npc = 21644, group = 610008158, suite = 2 },
    [9] = { npc = 21645, group = 610008159, suite = 2 },
    [10] = { npc = 21646, group = 610008160, suite = 2 }
}

function GetClientNpcSuite(born_id, npc_id, group_id)
    local record = records[born_id]
    if record and record.npc == npc_id and record.group == group_id then
        return record.suite
    end
    return 0
end
