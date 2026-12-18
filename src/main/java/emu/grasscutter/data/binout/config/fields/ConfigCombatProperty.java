package emu.grasscutter.data.binout.config.fields;

import lombok.*;
import com.google.gson.annotations.SerializedName;
import lombok.experimental.FieldDefaults;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ConfigCombatProperty {
    @SerializedName(value = "hp", alternate = {"HP"})
    float HP;
    boolean isLockHP;
    boolean isInvincible;
    boolean isGhostToAllied;
    float attack;
    @SerializedName(value = "defense", alternate = {"defence"})
    float defence;
    float weight;
    boolean useCreatorProperty;
}
