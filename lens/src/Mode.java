package local.phoenix.clearcamera;

enum Mode {
    PHOTO("Photo",false,""),
    VIDEO("Video",true,""),
    PRO("Pro",false,"ISO, shutter, focus and white balance"),
    PRO_VIDEO("Pro video",true,"Manual controls for 1080p"),
    NIGHT("Night",false,"Hold steady for low-light scenes"),
    FOOD("Food",false,"Warm, vivid color in saved shots"),
    PORTRAIT("Soft portrait",false,"Keep your subject centered for edge blur"),
    PANORAMA("Panorama",false,"Press shutter and pan smoothly left or right"),
    HIGHLIGHTS("Highlights",true,"8 seconds of video and 3 preview stills"),
    SLOW("Slow motion",true,"4× slower · 120 fps · silent"),
    SLOW8("Slow motion 8×",true,"240 fps · bright light · silent"),
    LAPSE("Time lapse",true,"10× speed · silent"),
    MONO("Monochrome",false,"Black and white photos"),
    SPORTS("Sports",false,"Fast action in daylight");
    final String title,summary;
    final boolean video;
    Mode(String t, boolean v,String s){title=t;video=v;summary=s;}
    boolean pro(){return this==PRO||this==PRO_VIDEO;}
    boolean slow(){return this==SLOW||this==SLOW8;}
    int fps(){return this==SLOW8?240:this==SLOW?120:30;}
    boolean sound(){return video&&!slow()&&this!=LAPSE;}
    boolean mainOnly(){return pro()||slow()||this==NIGHT||this==SPORTS||this==MONO;}
}
