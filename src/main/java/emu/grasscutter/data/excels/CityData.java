package emu.grasscutter.data.excels;

import emu.grasscutter.data.*;
import java.util.List;
import lombok.*;
import lombok.experimental.FieldDefaults;

@ResourceType(name = "CityConfigData.json", loadPriority = ResourceType.LoadPriority.HIGH)
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CityData extends GameResource {
    int cityId;
    int sceneId;
    List<Integer> areaIdVec;

    @Override
    public int getId() {
        return this.cityId;
    }

    // CityConfigData no longer supplies a scene. Areas load after cities, so resolve lazily.
    public int getSceneId() {
        if (sceneId != 0 || areaIdVec == null) return sceneId;
        for (int areaId : areaIdVec) {
            var area = GameData.getWorldAreaDataMap().get(areaId);
            if (area != null && area.getSceneId() != 0) return area.getSceneId();
        }
        return 0;
    }
}
