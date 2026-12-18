package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.QuestContent;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.VehicleInteractRspOuterClass.VehicleInteractRsp;
import emu.grasscutter.net.proto.VehicleInteractTypeOuterClass.VehicleInteractType;
import emu.grasscutter.net.proto.VehicleMemberOuterClass.VehicleMember;

public class PacketVehicleInteractRsp extends BasePacket {

    public PacketVehicleInteractRsp(Player player, int entityId, VehicleInteractType interactType) {
        super(PacketOpcodes.VehicleInteractRsp);
        VehicleInteractRsp.Builder proto = VehicleInteractRsp.newBuilder();

        GameEntity vehicle = player.getScene().getEntityById(entityId);

        if (vehicle instanceof EntityVehicle
                && (interactType == VehicleInteractType.VEHICLE_INTERACT_TYPE_IN
                    || interactType == VehicleInteractType.VEHICLE_INTERACT_TYPE_OUT)) {
            proto.setEntityId(vehicle.getId());
            proto.setGadgetId(((EntityVehicle) vehicle).getGadgetId());
            setVehicleState(proto, (EntityVehicle) vehicle);

            VehicleMember vehicleMember =
                    VehicleMember.newBuilder()
                            .setUid(player.getUid())
                            .setAvatarGuid(player.getTeamManager().getCurrentCharacterGuid())
                            .build();

            proto.setInteractType(interactType);
            proto.setMember(vehicleMember);

            switch (interactType) {
                case VEHICLE_INTERACT_TYPE_IN -> {
                    ((EntityVehicle) vehicle).getVehicleMembers().removeIf(member -> member.getUid() == player.getUid());
                    ((EntityVehicle) vehicle).getVehicleMembers().add(vehicleMember);
                    player
                            .getQuestManager()
                            .queueEvent(
                                    QuestContent.QUEST_CONTENT_ENTER_VEHICLE,
                                    ((EntityVehicle) vehicle).getGadgetId());
                }
                case VEHICLE_INTERACT_TYPE_OUT -> {
                    ((EntityVehicle) vehicle).getVehicleMembers().removeIf(member -> member.getUid() == player.getUid());
                }
                default -> {}
            }
        } else proto.setRetcode(-1);
        this.setData(proto.build());
    }

    public PacketVehicleInteractRsp(
            EntityVehicle vehicle, VehicleMember vehicleMember, VehicleInteractType interactType) {
        super(PacketOpcodes.VehicleInteractRsp);
        VehicleInteractRsp.Builder proto = VehicleInteractRsp.newBuilder();

        if (vehicle != null) {
            proto.setEntityId(vehicle.getId());
            proto.setGadgetId(vehicle.getGadgetId());
            setVehicleState(proto, vehicle);
            proto.setInteractType(interactType);
            proto.setMember(vehicleMember);

            switch (interactType) {
                case VEHICLE_INTERACT_TYPE_IN -> {
                    vehicle.getVehicleMembers().removeIf(member -> member.getUid() == vehicleMember.getUid());
                    vehicle.getVehicleMembers().add(vehicleMember);
                }
                case VEHICLE_INTERACT_TYPE_OUT -> {
                    vehicle.getVehicleMembers().removeIf(member -> member.getUid() == vehicleMember.getUid());
                }
                default -> {}
            }
        }
        this.setData(proto.build());
    }

    private static void setVehicleState(VehicleInteractRsp.Builder proto, EntityVehicle vehicle) {
        // The 4.8 receiver dereferences both vectors before finishing the boarding state.
        // These legacy carrier fields are mapped to vehicle_pos (7) and vehicle_rot (4).
        proto.setKKDFCJENDNI(vehicle.getPosition().toProto());
        proto.setJGOGBMEKOPP(vehicle.getRotation().toProto());
        // Native field 3 selects the Skiff/Sorush play mode; zero leaves it uninitialized.
        proto.setCJIMMADJKHD(vehicle.getVehicleTypeId());
    }
}
