# 앱은 R8 축소를 켜지 않으므로 규칙을 거의 쓰지 않습니다.
# JavaScript 인터페이스(@JavascriptInterface)는 난독화하지 않도록 이름을 고정합니다.
-keepclassmembers class com.couplediary.ourtwo.Bridge {
    public *;
}
