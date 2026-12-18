package emu.grasscutter.data.binout.config;

import emu.grasscutter.data.binout.config.fields.ConfigVehicle;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ConfigEntityGadget extends ConfigEntityBase {
    ConfigVehicle vehicle;
    // There are more values that can be added that might be useful in the json
}
