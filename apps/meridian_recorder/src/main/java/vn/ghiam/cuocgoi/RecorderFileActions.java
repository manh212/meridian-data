package vn.ghiam.cuocgoi;

import java.util.Arrays;
import java.util.List;

final class RecorderFileActions {
    enum Command {PLAY,RENAME,EDIT,SHARE,FAVORITE,PIN,BACKUP,EXPORT,INFO,SAVE_NOTE,OUTPUT,DELETE}

    static final class Action {
        final Command command;
        final String label;
        Action(Command command,String label){this.command=command;this.label=label;}
    }

    static List<Action> forFile(boolean favorite,boolean protectedFile){
        return Arrays.asList(
            new Action(Command.PLAY,"Phát bản ghi"),
            new Action(Command.RENAME,"Đổi tên và ghi chú"),
            new Action(Command.EDIT,"Chỉnh sửa bản ghi"),
            new Action(Command.SHARE,"Chia sẻ"),
            new Action(Command.FAVORITE,favorite?"Bỏ yêu thích":"Đánh dấu yêu thích"),
            new Action(Command.PIN,protectedFile?"Đổi hoặc gỡ PIN tệp":"Đặt PIN tệp"),
            new Action(Command.BACKUP,"Sao lưu lên đám mây"),
            new Action(Command.EXPORT,"Xuất tệp"),
            new Action(Command.INFO,"Thông tin tệp"),
            new Action(Command.SAVE_NOTE,"Lưu ghi chú sang Trình soạn thảo Meridian"),
            new Action(Command.OUTPUT,"Đổi đầu ra âm thanh"),
            new Action(Command.DELETE,"Xóa bản ghi")
        );
    }
}
