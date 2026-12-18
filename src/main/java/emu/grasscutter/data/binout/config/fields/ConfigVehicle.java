package emu.grasscutter.data.binout.config.fields;

import lombok.Data;

/** The vehicle section of ConfigGadget, including the client vehicle-state discriminator. */
@Data
public class ConfigVehicle {
    private String vehicleType;
    private int maxSeatCount;
    private int defaultLevel;
    private int serverBuffId;

    public int getVehicleTypeId() {
        if (vehicleType == null) return 0;
        // Native 4.8 MGABBIIEIFD: None=0, Ship=1, Skiff=2, Sorush=3.
        return switch (vehicleType) {
            case "Ship" -> 1;
            case "Skiff" -> 2;
            case "Sorush" -> 3;
            default -> 0;
        };
    }
}
