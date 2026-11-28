package org.hearth.extensions.example;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class ExtensionService extends Service {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private static final long MAX_FILE = 512L * 1024 * 1024;
    private static final Map<String,String> GLOSSARY;
    static { Map<String,String> words=new HashMap<>();words.put("salve","hello");words.put("aqua","water");words.put("amicus","friend");words.put("vita","life");GLOSSARY=Collections.unmodifiableMap(words); }

    @Override public IBinder onBind(Intent intent) { return messenger.getBinder(); }
    @Override public void onDestroy() { worker.shutdownNow(); super.onDestroy(); }
    private boolean receive(Message message) {
        Messenger reply = message.replyTo;
        if (reply == null) return true;
        int what = message.what;
        if (what == 1) {
            try (InputStream in = getAssets().open("descriptor.json")) {
                ByteArrayOutputStream descriptor=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
                while((n=in.read(b))>=0){descriptor.write(b,0,n);if(descriptor.size()>64*1024)throw new IOException("Descriptor too large");}
                send(reply,what,new String(descriptor.toByteArray(),StandardCharsets.UTF_8));
            } catch(Exception e) { sendError(reply,what,e); }
            return true;
        }
        if (what != 2) { sendError(reply,what,new IOException("Unknown protocol message")); return true; }
        Bundle data = message.getData();
        String raw = data.getString("json","");
        ParcelFileDescriptor input = data.getParcelable("input");
        ParcelFileDescriptor output = data.getParcelable("output");
        worker.execute(() -> {
            try {
                if (raw.getBytes(StandardCharsets.UTF_8).length>256*1024) throw new IOException("Request too large");
                JSONObject request = new JSONObject(raw);
                if (request.getInt("schemaVersion")!=1) throw new IOException("Protocol version");
                String text=request.getString("text");
                if(text.getBytes(StandardCharsets.UTF_8).length>64*1024) throw new IOException("Text too large");
                String result;
                boolean file=false;
                switch(request.getString("operation")) {
                    case "latin-glossary":
                        if (!"la".equals(request.getString("source")) || !"en".equals(request.getString("target"))) throw new IOException("Unsupported direction");
                        result=GLOSSARY.getOrDefault(text.trim().toLowerCase(Locale.ROOT),"Not in the example glossary"); break;
                    case "inspect-file":
                        if (input==null) throw new IOException("Input file required");
                        long size=0;
                        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(input)) {
                            byte[] b=new byte[65536]; int n;
                            while((n=in.read(b))>=0) {size+=n; if(size>MAX_FILE)throw new IOException("Input too large");}
                        }
                        result=size+" bytes"; break;
                    case "save-text":
                        if(output==null) throw new IOException("Output file required");
                        try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(output)) {out.write(text.getBytes(StandardCharsets.UTF_8));}
                        result="Text file written";file=true;break;
                    case "speak-local":
                        if(output==null) throw new IOException("Output file required");
                        speak(text,request.getString("target"),output);
                        result="Offline voice WAV written";file=true;break;
                    default: throw new IOException("Unknown operation");
                }
                send(reply,what,new JSONObject().put("schemaVersion",1).put("ok",true).put("text",result).put("file",file).toString());
            } catch(Exception e) {sendError(reply,what,e);}
            finally { try{if(input!=null)input.close();}catch(IOException ignored){} try{if(output!=null)output.close();}catch(IOException ignored){} }
        });
        return true;
    }
    private static boolean sameLanguage(Locale a,Locale b) {
        if(a.getLanguage().equalsIgnoreCase(b.getLanguage()))return true;
        try {return a.getISO3Language().equalsIgnoreCase(b.getISO3Language());}
        catch(MissingResourceException ignored){return false;}
    }
    private void speak(String text,String language,ParcelFileDescriptor output) throws Exception {
        if(text.trim().isEmpty() || text.length()>TextToSpeech.getMaxSpeechInputLength()) throw new IOException("Voice input empty or too long");
        CountDownLatch initialized=new CountDownLatch(1);
        AtomicInteger status=new AtomicInteger(TextToSpeech.ERROR);
        String preferred=android.provider.Settings.Secure.getString(getContentResolver(),"tts_default_synth");
        TextToSpeech tts=new TextToSpeech(this,s->{status.set(s);initialized.countDown();},preferred);
        File temp=File.createTempFile("speech-",".wav",getCacheDir());
        try {
            if(!initialized.await(20,TimeUnit.SECONDS)||status.get()!=TextToSpeech.SUCCESS)throw new IOException("Offline voice engine could not start");
            Locale locale=language.isEmpty()?Locale.getDefault():Locale.forLanguageTag(language);
            Set<Voice> voices=tts.getVoices();
            if(voices==null)voices=Collections.emptySet();
            String installed=voices.stream().filter(v->!v.isNetworkConnectionRequired()).map(v->v.getLocale().toLanguageTag()).distinct().sorted().collect(java.util.stream.Collectors.joining(","));
            Voice chosen=voices.stream().filter(v->!v.isNetworkConnectionRequired() &&
                sameLanguage(v.getLocale(),locale) &&
                (locale.getCountry().isEmpty()||v.getLocale().getCountry().equals(locale.getCountry())))
                .sorted(Comparator.comparingInt(Voice::getQuality).reversed()).findFirst()
                .orElseThrow(()->new IOException("No installed offline voice for "+locale.toLanguageTag()+"; engine="+tts.getDefaultEngine()+"; available="+installed));
            if(tts.setVoice(chosen)!=TextToSpeech.SUCCESS)throw new IOException("Cannot select offline voice");
            CountDownLatch complete=new CountDownLatch(1);
            AtomicInteger success=new AtomicInteger(TextToSpeech.ERROR);
            String id=UUID.randomUUID().toString();
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                @Override public void onStart(String u){}
                @Override public void onDone(String u){if(id.equals(u)){success.set(TextToSpeech.SUCCESS);complete.countDown();}}
                @Override public void onError(String u){if(id.equals(u)){complete.countDown();}}
            });
            if(tts.synthesizeToFile(text,new Bundle(),temp,id)!=TextToSpeech.SUCCESS ||
                !complete.await(120,TimeUnit.SECONDS)||success.get()!=TextToSpeech.SUCCESS)throw new IOException("Offline voice synthesis failed");
            if(temp.length()<44||temp.length()>MAX_FILE)throw new IOException("Unexpected WAV length");
            try(InputStream in=new FileInputStream(temp);OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(output)){
                byte[] header=new byte[12];if(in.read(header)!=12 || !new String(header,0,4,StandardCharsets.US_ASCII).equals("RIFF") ||
                    !new String(header,8,4,StandardCharsets.US_ASCII).equals("WAVE"))throw new IOException("Engine did not return WAV");
                out.write(header);byte[] b=new byte[65536];int n;while((n=in.read(b))>=0)out.write(b,0,n);
            }
        } finally {tts.stop();tts.shutdown();temp.delete();}
    }
    private static void send(Messenger reply,int what,String raw){
        try {Message message=Message.obtain(null,what);Bundle b=new Bundle();b.putString("json",raw);message.setData(b);reply.send(message);}
        catch(RemoteException ignored){}
    }
    private static void sendError(Messenger reply,int what,Exception error) {
        try{String e=Objects.toString(error.getMessage(),error.getClass().getSimpleName());send(reply,what,new JSONObject().put("schemaVersion",1).put("ok",false).put("error",e.substring(0,Math.min(e.length(),1024))).toString());}catch(Exception ignored){}
    }
}
