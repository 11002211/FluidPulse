# Manifest bileşenleri AAPT2 (aapt_rules.txt) tarafından otomatik korunur;
# burada yalnızca reflection / özel view / JS köprüsü noktaları dar tutulur.
-keep class com.pulsecapsule.oppo.BatteryChartView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes Signature,InnerClasses,EnclosingMethod
