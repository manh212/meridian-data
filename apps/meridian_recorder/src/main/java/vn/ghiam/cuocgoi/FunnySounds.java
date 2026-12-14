package vn.ghiam.cuocgoi;

/** Voice and EQ profiles from Meridian Recorder 1.6.1. Pure Java, no sampled audio. */
final class FunnySounds {
    static final String[] VOICES = {"Giọng bình thường", "Bé gái", "Em bé", "Giọng nữ", "Bé trai", "Giọng nam", "Người già", "Hồi hộp", "Sư tử", "Người khổng lồ", "Chóng mặt", "Say rượu", "Sóc chuột", "Ong", "Cừu", "Robot", "Tiếng vọng", "Robot kim loại", "Người ngoài hành tinh", "Người ngoài hành tinh trầm", "Khí heli", "Giọng khí nặng", "Thây ma", "Quái vật", "Bóng ma", "Thần chết", "Ác quỷ", "Bóng tối", "Tiệc tùng", "Hang động", "Hẻm núi", "Hội trường", "Dưới nước", "Xa xăm", "Tăng tốc", "Chậm lại", "Loa phóng thanh", "Cảnh sát truy đuổi", "Radio cũ", "Vang nhà thờ", "Quạt máy", "Rung giọng", "Hợp giọng", "Giọng lạ", "Điện thoại", "Đại thánh đường", "Máy hát cổ", "Tăng âm trầm", "Giọng trầm sâu", "Karaoke", "Phòng thu"};
    static final String[] MUSIC = {"Bình thường", "Rock", "Pop", "Jazz", "Cổ điển", "Giọng hát"};
    static final class Profile {
        double pitch, speed=1, low, mid, high, ring, tremolo, depth, chorus, flange, echo, feedback, reverb, distortion, lowpass, highpass;
    }
    static Profile profile(int id) {
        Profile p=new Profile();
        switch(id) {
        case 1:p.pitch=5;p.high=2;break; case 2:p.pitch=7;p.speed=1.06;break;
        case 3:p.pitch=3;p.low=-2;p.high=2;break;case 4:p.pitch=3;p.speed=1.04;p.low=1;break;
        case 5:p.pitch=-3;p.low=3;break;case 6:p.pitch=-1;p.tremolo=5;p.depth=.12;p.high=-3;break;
        case 7:p.tremolo=9;p.depth=.4;p.pitch=1;break;
        case 8:p.pitch=-7;p.distortion=2;p.low=5;break;case 9:p.pitch=-8;p.speed=.88;break;
        case 10:p.flange=1;p.tremolo=2;p.depth=.4;break;case 11:p.pitch=-2;p.speed=.85;p.chorus=.8;break;
        case 12:p.pitch=9;p.speed=1.12;break;case 13:p.pitch=8;p.ring=110;break;
        case 14:p.pitch=2;p.tremolo=6;p.depth=.85;break;case 15:p.ring=70;p.lowpass=4500;break;
        case 16:p.echo=.24;p.feedback=.42;break;case 17:p.ring=120;p.distortion=1.4;p.flange=.4;break;
        case 18:p.pitch=4;p.flange=.8;p.echo=.12;p.feedback=.2;break;
        case 19:p.pitch=-5;p.ring=45;p.chorus=.6;break;
        case 20:p.pitch=10;break;case 21:p.pitch=-10;break;
        case 22:p.pitch=-5;p.speed=.82;p.distortion=1.2;break;
        case 23:p.pitch=-8;p.ring=30;p.distortion=2;break;
        case 24:p.pitch=3;p.reverb=.6;p.tremolo=3;p.depth=.4;break;
        case 25:p.pitch=-6;p.echo=.3;p.feedback=.5;break;
        case 26:p.pitch=-4;p.distortion=2.5;p.chorus=.8;break;
        case 27:p.pitch=-3;p.lowpass=1800;p.reverb=.45;break;
        case 28:p.chorus=.9;p.echo=.15;p.feedback=.2;break;
        case 29:p.reverb=.65;p.echo=.14;p.feedback=.3;break;
        case 30:p.echo=.42;p.feedback=.55;p.reverb=.3;break;
        case 31:p.reverb=.45;break;case 32:p.lowpass=1100;p.flange=.9;break;
        case 33:p.lowpass=2400;p.highpass=350;p.reverb=.5;break;
        case 34:p.speed=1.45;break;case 35:p.speed=.7;break;
        case 36:p.highpass=600;p.lowpass=2800;p.distortion=2;break;
        case 37:p.pitch=2;p.tremolo=2;p.depth=.3;p.echo=.12;p.feedback=.25;break;
        case 38:p.highpass=450;p.lowpass=2700;p.distortion=1.5;break;
        case 39:p.reverb=.6;break;case 40:p.tremolo=24;p.depth=.9;break;
        case 41:p.tremolo=6;p.depth=.65;break;case 42:p.chorus=1;break;
        case 43:p.pitch=1;p.flange=.6;p.tremolo=8;p.depth=.15;break;
        case 44:p.highpass=300;p.lowpass=3400;break;
        case 45:p.reverb=.8;p.echo=.19;p.feedback=.35;break;
        case 46:p.highpass=650;p.lowpass=2400;p.tremolo=.8;p.depth=.12;p.distortion=.8;break;
        case 47:p.low=9;p.mid=-1;break;case 48:p.pitch=-5;p.low=4;p.high=-2;break;
        case 49:p.reverb=.25;p.echo=.1;p.feedback=.15;p.mid=2;break;
        case 50:p.mid=3;p.high=2;p.low=-2;break;
        default:break;
        }
        return p;
    }
    static EditOptions effective(EditOptions original) {
        EditOptions o=original.copy();Profile p=profile(o.funnyVoice);double amount=o.funnyStrength/100.0;
        o.pitch+=p.pitch*amount;o.speed*=Math.pow(p.speed,amount);o.bassDb+=p.low*amount;o.midDb+=p.mid*amount;o.trebleDb+=p.high*amount;
        double[][] eq={{0,0,0},{4,-2,3},{-1,3,2},{3,1,2},{2,-1,1},{-3,4,1}};
        o.bassDb+=eq[o.funnyMusic][0];o.midDb+=eq[o.funnyMusic][1];o.trebleDb+=eq[o.funnyMusic][2];
        // Stay inside the editor's supported envelope when combining manual edits and presets.
        o.speed=Math.max(.5f,Math.min(2f,o.speed));
        o.pitch=Math.max(-12,Math.min(12,o.pitch));
        o.bassDb=Math.max(-12,Math.min(12,o.bassDb));
        o.midDb=Math.max(-12,Math.min(12,o.midDb));
        o.trebleDb=Math.max(-12,Math.min(12,o.trebleDb));
        return o;
    }
    private FunnySounds(){}
}
