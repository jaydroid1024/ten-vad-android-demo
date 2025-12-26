# Add project specific ProGuard rules here.

# Keep TenVad JNI methods
-keep class com.example.tenvaddemo.TenVad {
    native <methods>;
}
