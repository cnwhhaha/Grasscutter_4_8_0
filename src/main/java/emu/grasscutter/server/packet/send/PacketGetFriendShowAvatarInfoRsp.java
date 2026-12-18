package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetFriendShowAvatarInfoRspOuterClass.GetFriendShowAvatarInfoRsp;
import emu.grasscutter.net.proto.ShowAvatarInfoOuterClass.ShowAvatarInfo;
import java.util.List;

@Opcodes(PacketOpcodes.GetFriendShowAvatarInfoRsp)
public class PacketGetFriendShowAvatarInfoRsp extends BasePacket {

    public PacketGetFriendShowAvatarInfoRsp(int uid, List<ShowAvatarInfo> showAvatarInfoList) {
        this(uid, showAvatarInfoList, 0);
    }

    public PacketGetFriendShowAvatarInfoRsp(
            int uid, List<ShowAvatarInfo> showAvatarInfoList, int retcode) {
        super(PacketOpcodes.GetFriendShowAvatarInfoRsp);

        GetFriendShowAvatarInfoRsp.Builder p =
                GetFriendShowAvatarInfoRsp.newBuilder()
                        .setUid(uid)
                        .setRetcode(retcode)
                        .addAllShowAvatarInfoList(showAvatarInfoList);

        this.setData(p.build());
    }
}
