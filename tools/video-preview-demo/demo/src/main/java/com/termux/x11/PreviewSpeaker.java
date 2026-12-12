package com.termux.x11;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Playback only. Both ends of the PCM stream are in the demo's private directory. */
final class PreviewSpeaker implements AutoCloseable {
    private volatile boolean closed;
    private volatile LocalSocket socket;
    void start(File path) {
        new Thread(()->{
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO); }
            catch(SecurityException ignored) { /* Playback can use a normal-priority thread. */ }
            long deadline=android.os.SystemClock.elapsedRealtime()+90000;
            while(!closed && android.os.SystemClock.elapsedRealtime()<deadline) {
                try(LocalSocket peer=new LocalSocket()) {
                    socket=peer;
                    peer.connect(new LocalSocketAddress(path.getPath(),LocalSocketAddress.Namespace.FILESYSTEM));
                    if(closed)return;
                    AudioFormat format=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
                    int minimum=AudioTrack.getMinBufferSize(48000,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
                    AudioTrack track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                            .setAudioFormat(format).setBufferSizeInBytes(Math.max(16384,minimum)).setTransferMode(AudioTrack.MODE_STREAM).build();
                    try {
                        track.play(); InputStream input=peer.getInputStream();byte[] buffer=new byte[8192];
                        for(int n;!closed && (n=input.read(buffer))>0;) {
                            int offset=0;
                            while(!closed && offset<n) {
                                int written=track.write(buffer,offset,n-offset,AudioTrack.WRITE_BLOCKING);
                                if(written<=0)return;
                                offset+=written;
                            }
                        }
                    } finally {track.release();}
                    return;
                } catch(IOException e) {
                    if(closed)return;
                    try{Thread.sleep(200);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}
                } catch(RuntimeException e) {android.util.Log.w("PreviewSpeaker","Speaker unavailable",e);return;}
            }
        },"preview-speaker").start();
    }
    @Override public void close() {
        closed=true;LocalSocket current=socket;
        if(current!=null)try{current.close();}catch(IOException ignored){}
    }
}
