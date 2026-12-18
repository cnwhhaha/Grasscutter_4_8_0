package emu.grasscutter.net.proto48;

/** 4.8 entry requests absent from the bundled legacy schema. */
public final class ActivityEntryMessages48 {
    private ActivityEntryMessages48() {}
    public static int opcode(String name) {
        return name.equals("RoleCombatEnterRestRoomReq") ? 6994 : 0; // PAIANGNIKJJ, empty
    }
}
