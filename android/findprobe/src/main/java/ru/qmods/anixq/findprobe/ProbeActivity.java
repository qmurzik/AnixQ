package ru.qmods.anixq.findprobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ProbeActivity extends Activity {
    private static final int BG=0xFF11101D, PANEL=0xFF252235, TEXT=0xFFF5F1FF, MUTED=0xFFB6B0C8, ACCENT=0xFFB9AAFF;
    private static final String BASE="https://22.findanime.me";
    private static final String TITLE=BASE+"/reinkarnaciia_bezrabotnogo__istoriia_o_prikliucheniiah_v_drugom_mire_sezon_3";
    private static final String EPISODE=TITLE+"/series11";
    private static final int PICK_VIDEO=42;
    private final ExecutorService network=Executors.newSingleThreadExecutor();
    private ExoPlayer engine;
    private TextView results, mediaResult;
    private String playbackStatus="Тест не запущен";
    private String playbackSource="—";
    private boolean destroyed=false;
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+0.5f);}
    private GradientDrawable shape(int c,int radius){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(radius));return g;}
    private LinearLayout layout(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView label(String s,float size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(3),1f);return t;}
    private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    private void heading(LinearLayout l,String s){TextView x=label(s,19,TEXT);x.setTypeface(null,Typeface.BOLD);l.addView(x);}
    private LinearLayout card(LinearLayout parent){LinearLayout c=layout();c.setBackground(shape(PANEL,20));c.setPadding(dp(16),dp(16),dp(16),dp(16));parent.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(parent,12);return c;}
    private Button button(LinearLayout l,String text,Runnable action){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(BG);b.setTypeface(null,Typeface.BOLD);b.setBackgroundTintList(ColorStateList.valueOf(ACCENT));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.topMargin=dp(8);l.addView(b,p);b.setOnClickListener(v->action.run());return b;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=layout();root.setPadding(dp(18),dp(14),dp(18),dp(20));
        scroll.addView(root,new ScrollView.LayoutParams(-1,-2));setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets sys=in.getInsets(WindowInsets.Type.systemBars());v.setPadding(sys.left,sys.top,sys.right,sys.bottom);}
            else v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());
            return in;
        });
        scroll.requestApplyInsets();
        TextView brand=label("ANIXQ  /  ЛАБОРАТОРИЯ",12,ACCENT);brand.setTypeface(null,Typeface.BOLD);root.addView(brand);
        TextView title=label("FindAnime\nДиагностика",30,TEXT);title.setTypeface(null,Typeface.BOLD);root.addView(title);gap(root,8);
        root.addView(label("Отдельное тестовое приложение • Media3 1.5.1\nОсновная AnixQ и её аккаунты не изменяются.",13,MUTED));gap(root,18);
        LinearLayout c=card(root);heading(c,"01 · Доступность");
        c.addView(label("Проверка общедоступной страницы и серии из вашей сети. Только HTTP-статус и время ответа, без загрузки видео, авторизации или скрытых API.",13,MUTED));
        EditText page=new EditText(this);page.setSingleLine(true);page.setTextColor(TEXT);page.setHintTextColor(MUTED);page.setText(EPISODE);page.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);c.addView(page);
        results=label("Проверка ещё не запущена.",14,TEXT);results.setTextIsSelectable(true);
        Button[] probe={null};probe[0]=button(c,"Проверить страницы",()->{
            final String custom=page.getText().toString().trim();
            if(!ProbeRules.findAnimePage(custom)){results.setText("Укажите HTTPS-адрес страницы findanime.me без параметров.");return;}
            probe[0].setEnabled(false);results.setText("Проверяю…");
            network.submit(()->{
                String a=request("Главная",BASE+"/"),b=request("Тайтл",TITLE),d=request("Серия",custom);
                runOnUiThread(()->{if(!destroyed){results.setText(a+"\n"+b+"\n"+d);probe[0].setEnabled(true);}});
            });
        });
        button(c,"Открыть страницу в браузере",()->{
            String u=page.getText().toString().trim();
            if(!ProbeRules.findAnimePage(u)){results.setText("Некорректный адрес FindAnime.");return;}
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u)));}catch(Exception ex){results.setText("Нет доступного браузера.");}
        });
        gap(c,10);c.addView(results);
        LinearLayout p=card(root);heading(p,"02 · Нативный плеер");
        p.addView(label("Сначала локальный немой ролик. Затем можно проверить собственное видео или разрешённый сервисом поток. Подключение к видеокаталогу FindAnime пока не реализовано.",13,MUTED));gap(p,9);
        engine=new ExoPlayer.Builder(this).build();
        PlayerView pv=new PlayerView(this);pv.setPlayer(engine);pv.setUseController(true);pv.setBackgroundColor(Color.BLACK);p.addView(pv,new LinearLayout.LayoutParams(-1,dp(210)));
        mediaResult=label("Тест не запущен",13,MUTED);p.addView(mediaResult);
        engine.addListener(new Player.Listener(){
            @Override public void onPlaybackStateChanged(int s){
                if(s==Player.STATE_BUFFERING)writeMedia("Буферизация…");
                if(s==Player.STATE_READY)writeMedia("Готово • "+format(engine.getDuration())+" • "+engine.getVideoSize().width+"×"+engine.getVideoSize().height);
                if(s==Player.STATE_ENDED)writeMedia("Дошло до конца • "+format(engine.getDuration()));
            }
            @Override public void onIsPlayingChanged(boolean playing){if(playing)writeMedia("Воспроизводится • "+format(engine.getDuration())+" • "+engine.getVideoSize().width+"×"+engine.getVideoSize().height);}
            @Override public void onPlayerError(PlaybackException e){writeMedia("Ошибка Media3: "+e.getErrorCodeName());}
        });
        button(p,"Воспроизвести локальный тест",()->play(Uri.parse("android.resource://"+getPackageName()+"/raw/silent_probe"),"video/mp4","Локальный немой тест"));
        button(p,"Открыть мой видеофайл",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE);
            try{startActivityForResult(i,PICK_VIDEO);}catch(Exception e){writeMedia("Файловый менеджер недоступен.");}
        });
        button(p,"Проверить перемотку на 50%",()->{
            long duration=engine.getDuration();
            if(duration>0 && engine.isCurrentMediaItemSeekable()){engine.seekTo(duration/2);writeMedia("Перемотка → "+format(duration/2));}
            else writeMedia("Перемотка недоступна для текущего потока.");
        });
        gap(p,12);p.addView(label("Разрешённая ссылка HTTPS",14,TEXT));
        EditText stream=new EditText(this);stream.setSingleLine(true);stream.setTextColor(TEXT);stream.setHintTextColor(MUTED);stream.setHint("Ссылка на тестовый MP4 / HLS / DASH");stream.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);stream.setSaveEnabled(false);p.addView(stream);
        Spinner format=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Авто по расширению","HLS","DASH","MP4"});format.setAdapter(adapter);p.addView(format);
        CheckBox auth=new CheckBox(this);auth.setText("У меня есть право воспроизводить этот поток");auth.setTextColor(MUTED);p.addView(auth);
        button(p,"Проверить поток",()->{
            String raw=stream.getText().toString().trim(),mime=ProbeRules.mediaMime(raw,format.getSelectedItemPosition());
            if(!auth.isChecked()||mime==null){writeMedia("Подтвердите права и укажите HTTPS-ссылку поддерживаемого формата.");return;}
            play(Uri.parse(raw),mime,"Разрешённый сетевой поток");
        });
        LinearLayout report=card(root);heading(report,"03 · Отчёт");
        report.addView(label("Скопируй результат и пришли Кире. Ссылки тестовых видеопотоков, токены и пароли в отчёт не попадают.",13,MUTED));
        button(report,"Скопировать диагностику",()->{
            String data="FindAnime Test 0.1\nAndroid "+Build.VERSION.RELEASE+"\n"+results.getText()+"\nMedia3 1.5.1\n"+playbackSource+"\n"+playbackStatus;
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("AnixQ FindAnime Test",data));
            Toast.makeText(this,"Отчёт скопирован",Toast.LENGTH_SHORT).show();
        });
    }
    private void play(Uri uri,String mime,String source){
        playbackSource=source;writeMedia("Подготовка…");
        MediaItem.Builder b=new MediaItem.Builder().setUri(uri);
        if(mime!=null)b.setMimeType(mime);
        engine.setMediaItem(b.build());engine.prepare();engine.play();
    }
    private void writeMedia(String s){playbackStatus=s;if(mediaResult!=null)mediaResult.setText(s);}
    private static String format(long ms){return ms>0?String.format(java.util.Locale.ROOT,"%d:%02d",ms/60000,(ms/1000)%60):"—";}
    private static String request(String name,String url){
        long start=SystemClock.elapsedRealtime();HttpURLConnection con=null;
        try{
            URI u=ProbeRules.httpsUri(url);if(u==null||!ProbeRules.findAnimePage(url))return name+": некорректный адрес";
            con=(HttpURLConnection)u.toURL().openConnection();con.setInstanceFollowRedirects(false);
            con.setRequestMethod("GET");con.setRequestProperty("Accept","text/html");con.setRequestProperty("User-Agent","AnixQ FindAnime Test/0.1");
            con.setConnectTimeout(7000);con.setReadTimeout(7000);int code=con.getResponseCode();
            return name+": HTTP "+code+" · "+(SystemClock.elapsedRealtime()-start)+" мс · "+ProbeRules.status(code);
        }catch(Exception e){return name+": "+e.getClass().getSimpleName()+" ("+(SystemClock.elapsedRealtime()-start)+" мс)";}
        finally{if(con!=null)con.disconnect();}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==PICK_VIDEO&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null)play(data.getData(),null,"Локальный файл");
    }
    @Override protected void onStop(){super.onStop();if(engine!=null)engine.pause();}
    @Override protected void onDestroy(){destroyed=true;network.shutdownNow();if(engine!=null){engine.release();engine=null;}super.onDestroy();}
}
