# Cast reads this class name from manifest metadata.
-keep,allowoptimization class dev.airflix.nativeapp.AirflixCastOptionsProvider {
    public <init>();
}

# WorkManager persists the worker class name across app updates.
-keep,allowoptimization class dev.airflix.nativeapp.NativeDownloadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# libtorrent's native library calls methods on the generated JNI bridge by name.
-keep,allowoptimization class org.libtorrent4j.swig.libtorrent_jni { *; }
