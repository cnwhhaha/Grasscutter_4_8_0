package emu.grasscutter.data.excels;

import com.google.gson.annotations.SerializedName;
import emu.grasscutter.data.*;
import emu.grasscutter.game.player.Player;
import lombok.Getter;

@ResourceType(name = "ProfilePictureExcelConfigData.json")
@Getter
public final class ProfilePictureData extends GameResource {
    private int id;
    @SerializedName(value = "unlockType", alternate = "KPEKBDJLINF")
    private String unlockType;
    private int unlockParam;

    public boolean isUnlocked(Player player) {
        if (unlockType == null) return false;
        return switch (unlockType) {
            case "PROFILE_PICTURE_UNLOCK_BY_AVATAR" -> player.getAvatars().hasAvatar(unlockParam);
            case "PROFILE_PICTURE_UNLOCK_BY_COSTUME" -> player.getCostumeList().contains(unlockParam);
            case "PROFILE_PICTURE_UNLOCK_BY_PARENT_QUEST" -> {
                var quest = player.getQuestManager().getMainQuestById(unlockParam);
                yield quest != null && quest.isFinished();
            }
            case "PROFILE_PICTURE_UNLOCK_BY_ITEM" -> player.getInventory().getItemCountById(unlockParam) > 0;
            default -> false;
        };
    }

    public int avatarId() {
        if ("PROFILE_PICTURE_UNLOCK_BY_AVATAR".equals(unlockType)) return unlockParam;
        if ("PROFILE_PICTURE_UNLOCK_BY_COSTUME".equals(unlockType)) {
            var costume = GameData.getAvatarCostumeDataMap().get(unlockParam);
            return costume == null ? 0 : costume.getCharacterId();
        }
        return 0;
    }

    public int costumeId() {
        return "PROFILE_PICTURE_UNLOCK_BY_COSTUME".equals(unlockType) ? unlockParam : 0;
    }
}
