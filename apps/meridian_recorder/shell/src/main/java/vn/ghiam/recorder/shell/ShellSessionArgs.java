package vn.ghiam.recorder.shell;

public final class ShellSessionArgs {
    public final String token;
    public final String ownerPackage;

    private ShellSessionArgs(String token,String ownerPackage){this.token=token;this.ownerPackage=ownerPackage;}

    public static ShellSessionArgs parse(String[] values){
        if(values==null||values.length!=2||values[0]==null||values[1]==null
                ||!values[0].matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")
                ||!values[1].matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")){
            throw new IllegalArgumentException("Cần mã phiên và tên gói Meridian hợp lệ");
        }
        return new ShellSessionArgs(values[0],values[1]);
    }
}
