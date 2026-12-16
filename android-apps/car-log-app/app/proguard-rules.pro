# 앱은 페이지·웹뷰 다리만 쓰므로 난독화를 켜지 않습니다. 참고용 기본 규칙입니다.
-keepclassmembers class com.carlog.app.MainActivity$Bridge {
    public *;
}
