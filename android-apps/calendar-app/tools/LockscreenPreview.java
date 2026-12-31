import com.calendarmanager.calendar.core.Categories;
import com.calendarmanager.calendar.core.Event;
import com.calendarmanager.calendar.core.EventCategory;
import com.calendarmanager.calendar.core.Events;
import com.calendarmanager.calendar.core.LAlign;
import com.calendarmanager.calendar.core.LBackground;
import com.calendarmanager.calendar.core.LCircle;
import com.calendarmanager.calendar.core.LLine;
import com.calendarmanager.calendar.core.LOp;
import com.calendarmanager.calendar.core.LRoundRect;
import com.calendarmanager.calendar.core.LRoundRectStroke;
import com.calendarmanager.calendar.core.LScene;
import com.calendarmanager.calendar.core.LText;
import com.calendarmanager.calendar.core.LockscreenInput;
import com.calendarmanager.calendar.core.LockscreenScene;
import com.calendarmanager.calendar.core.LockscreenSettings;
import com.calendarmanager.calendar.core.LockscreenTodo;
import com.calendarmanager.calendar.core.LockscreenTodos;
import com.calendarmanager.calendar.core.json.Json;
import com.calendarmanager.calendar.core.json.JsonValue;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * 잠금화면 배경 미리보기 PNG 그리기 — 개발용 도구(APK 에는 들어가지 않는다).
 *
 * 앱의 `lockscreen/LockscreenRenderer` 와 **같은 장면**(LockscreenScene — 순수 Kotlin)을 java.awt 로 그려
 * 미리보기 PNG 가 실기기에서 만들어질 잠금화면 배경과 같은 배치·글자·색이 되게 한다.
 *
 * 빌드된 앱 클래스를 classpath 에 두고 JDK 의 javac 로 컴파일한다:
 * <pre>
 *   javac -encoding UTF-8 -cp app/build/tmp/kotlin-classes/debug:&lt;kotlin-stdlib.jar&gt; -d build/preview-tool tools/LockscreenPreview.java
 *   java -Djava.awt.headless=true -cp app/build/tmp/kotlin-classes/debug:&lt;kotlin-stdlib.jar&gt;:build/preview-tool \
 *        LockscreenPreview /workspace/downloads 2026-12-31
 * </pre>
 */
public class LockscreenPreview {

    public static void main(String[] args) throws Exception {
        String outDir = args.length > 0 ? args[0] : "/workspace/downloads";
        String today = args.length > 1 ? args[1] : "2026-12-31";
        int width = 1080;
        int height = 2400;

        JsonValue.Obj doc = Json.INSTANCE.parseObjectOrNull(sampleJson());
        List<Event> events = Events.INSTANCE.fromDocument(doc);
        List<EventCategory> cats = Categories.INSTANCE.forDocument(null);
        List<LockscreenTodo> todos = LockscreenTodos.INSTANCE.fromDocument(doc);

        LockscreenSettings settingsA = LockscreenSettings.Companion.decode(null);
        LockscreenSettings settingsB = LockscreenSettings.Companion.decode("{\"mode\":\"dot_months\"}");

        LockscreenInput inA = new LockscreenInput(today, events, cats, todos, settingsA, width, height);
        LockscreenInput inB = new LockscreenInput(today, events, cats, todos, settingsB, width, height);

        File fa = render(LockscreenScene.INSTANCE.build(inA), new File(outDir, "lockscreen-v1220-preview-A.png"));
        File fb = render(LockscreenScene.INSTANCE.build(inB), new File(outDir, "lockscreen-v1220-preview-B.png"));
        File ma = withMockLockscreen(fa, new File(outDir, "lockscreen-v1220-preview-A-mock.png"));
        File mb = withMockLockscreen(fb, new File(outDir, "lockscreen-v1220-preview-B-mock.png"));
        System.out.println("A      : " + fa.getAbsolutePath() + " (" + fa.length() + " B)");
        System.out.println("B      : " + fb.getAbsolutePath() + " (" + fb.length() + " B)");
        System.out.println("A mock : " + ma.getAbsolutePath() + " (" + ma.length() + " B)");
        System.out.println("B mock : " + mb.getAbsolutePath() + " (" + mb.length() + " B)");
    }

    /** 2026-12-31(목) 기준 한 주를 채운 예시 문서 — 일정수첩 문서 모양 그대로. */
    private static String sampleJson() {
        return "{\n"
            + "  \"version\": 1,\n"
            + "  \"events\": [\n"
            + "    { \"id\": \"trip\", \"date\": \"2026-12-27\", \"endDate\": \"2027-01-02\", \"title\": \"미국 여행\", \"kind\": \"anniversary\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"m1\", \"date\": \"2026-12-28\", \"time\": \"10:00\", \"title\": \"주간 회의\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"c1\", \"date\": \"2026-12-28\", \"endDate\": \"2026-12-29\", \"title\": \"겨울 콘텐츠 시안 마감\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a1\", \"date\": \"2026-12-29\", \"title\": \"겨울 콘텐츠 최종 점검\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a2\", \"date\": \"2026-12-30\", \"time\": \"14:00\", \"title\": \"클라이언트 미팅\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a3\", \"date\": \"2026-12-30\", \"time\": \"18:00\", \"title\": \"라온 목욕\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a4\", \"date\": \"2026-12-31\", \"title\": \"가족 저녁\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a5\", \"date\": \"2026-12-31\", \"time\": \"10:00\", \"title\": \"연말 정산\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a6\", \"date\": \"2026-12-31\", \"time\": \"15:00\", \"title\": \"병원 예약\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a7\", \"date\": \"2026-12-31\", \"time\": \"18:30\", \"title\": \"송년회\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a8\", \"date\": \"2027-01-01\", \"time\": \"09:30\", \"title\": \"신년 계획\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a9\", \"date\": \"2027-01-01\", \"title\": \"겨울 숲 산책\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"a10\", \"date\": \"2027-01-02\", \"time\": \"10:30\", \"title\": \"브런치 약속\", \"kind\": \"personal\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"p1\", \"date\": \"2026-12-20\", \"title\": \"지난주 일정\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"n1\", \"date\": \"2027-01-05\", \"time\": \"11:00\", \"title\": \"다음주 일정\", \"kind\": \"work\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" },\n"
            + "    { \"id\": \"bday\", \"date\": \"2027-03-14\", \"title\": \"생일\", \"kind\": \"anniversary\", \"createdAt\": \"2026-12-01T00:00:00.000Z\" }\n"
            + "  ],\n"
            + "  \"todos\": [\n"
            + "    { \"id\": \"t1\", \"text\": \"내년 사업 계획안 마무리하기\", \"kind\": \"work\", \"pinned\": true, \"done\": false, \"due\": { \"date\": \"2027-01-01\" } },\n"
            + "    { \"id\": \"t2\", \"text\": \"12월 로드맵 초안 작성하기\", \"kind\": \"work\", \"pinned\": true, \"done\": false, \"due\": { \"date\": \"2027-01-08\" } },\n"
            + "    { \"id\": \"t3\", \"text\": \"올해 포트폴리오 정리하기\", \"kind\": \"work\", \"pinned\": true, \"done\": false, \"due\": { \"date\": \"2027-01-15\" } },\n"
            + "    { \"id\": \"t4\", \"text\": \"주가\", \"kind\": \"personal\", \"pinned\": true, \"done\": false, \"due\": { \"date\": \"2027-01-31\" } },\n"
            + "    { \"id\": \"t5\", \"text\": \"장보기\", \"kind\": \"personal\", \"pinned\": false, \"done\": false, \"due\": { \"date\": \"2026-12-31\" } },\n"
            + "    { \"id\": \"t6\", \"text\": \"책 읽기\", \"kind\": \"personal\", \"pinned\": false, \"done\": false },\n"
            + "    { \"id\": \"t7\", \"text\": \"연말 카드 보내기\", \"kind\": \"personal\", \"pinned\": false, \"done\": false, \"due\": { \"date\": \"2027-01-01\" } }\n"
            + "  ]\n"
            + "}";
    }

    // ------------------------------ java.awt 렌더러 ------------------------------

    private static Font loadFont(String path, Font fallback) {
        try {
            File f = new File(path);
            if (!f.isFile()) return fallback;
            return Font.createFont(Font.TRUETYPE_FONT, f);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Font regular() {
        return loadFont("/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf", new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    private static Font bold() {
        Font f = loadFont("/workspace/secretray/desktop-calendar/native/assets/Pretendard-Bold.otf", null);
        if (f != null) return f;
        f = loadFont("/usr/share/fonts/truetype/freefont/FreeSansBold.ttf", null);
        return f != null ? f : regular();
    }

    private static File render(LScene scene, File out) throws Exception {
        int W = scene.getWidth();
        int H = scene.getHeight();
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        // 바탕 — 기본 다크 그라데이션(사진 배경은 미리보기 도구에서 그리지 않는다)
        LBackground.DarkGradient grad = new LBackground.DarkGradient(0xFF2B3040, 0xFF15171F, 0xFF090A0D);
        if (scene.getBackground() instanceof LBackground.DarkGradient) {
            grad = (LBackground.DarkGradient) scene.getBackground();
        }
        g.setPaint(new LinearGradientPaint(
            new Point2D.Float(0f, 0f), new Point2D.Float(0f, (float) H),
            new float[] { 0f, 0.55f, 1f },
            new Color[] { new Color(grad.getTop(), true), new Color(grad.getMid(), true), new Color(grad.getBottom(), true) }));
        g.fillRect(0, 0, W, H);

        Font fReg = regular();
        Font fBold = bold();
        for (LOp op : scene.getOps()) {
            if (op instanceof LRoundRect) {
                LRoundRect r = (LRoundRect) op;
                g.setColor(new Color(r.getColor(), true));
                g.fill(new RoundRectangle2D.Float(r.getX(), r.getY(), r.getW(), r.getH(), r.getR() * 2f, r.getR() * 2f));
            } else if (op instanceof LRoundRectStroke) {
                LRoundRectStroke r = (LRoundRectStroke) op;
                g.setColor(new Color(r.getColor(), true));
                g.setStroke(new BasicStroke(r.getStroke()));
                g.draw(new RoundRectangle2D.Float(r.getX(), r.getY(), r.getW(), r.getH(), r.getR() * 2f, r.getR() * 2f));
            } else if (op instanceof LCircle) {
                LCircle c = (LCircle) op;
                Ellipse2D.Float shape = new Ellipse2D.Float(c.getCx() - c.getR(), c.getCy() - c.getR(), c.getR() * 2f, c.getR() * 2f);
                if (c.getFill() != null) {
                    g.setColor(new Color(c.getFill(), true));
                    g.fill(shape);
                }
                if (c.getStroke() != null) {
                    g.setColor(new Color(c.getStroke(), true));
                    g.setStroke(new BasicStroke(c.getStrokeWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(shape);
                }
            } else if (op instanceof LLine) {
                LLine l = (LLine) op;
                g.setColor(new Color(l.getColor(), true));
                g.setStroke(new BasicStroke(l.getWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Float(l.getX1(), l.getY1(), l.getX2(), l.getY2()));
            } else if (op instanceof LText) {
                LText t = (LText) op;
                g.setFont((t.getBold() ? fBold : fReg).deriveFont(Font.PLAIN, t.getSize()));
                int tw = g.getFontMetrics().stringWidth(t.getText());
                float tx = t.getX();
                if (t.getAlign() == LAlign.CENTER) tx -= tw / 2f;
                else if (t.getAlign() == LAlign.RIGHT) tx -= tw;
                g.setColor(new Color(t.getColor(), true));
                g.drawString(t.getText(), tx, t.getBaseline());
                if (t.getStrike()) {
                    g.setStroke(new BasicStroke(Math.max(1f, t.getSize() * 0.07f)));
                    float sy = t.getBaseline() - t.getSize() * 0.32f;
                    g.draw(new Line2D.Float(tx, sy, tx + tw, sy));
                }
            }
        }
        g.dispose();
        if (out.getParentFile() != null) out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
        return out;
    }

    /** 갤럭시 One UI 잠금화면처럼 위에 큰 시계·날짜, 아래에 안내를 얹어 실제 모습을 가늠해 본다. */
    private static File withMockLockscreen(File wallpaper, File out) throws Exception {
        BufferedImage img = ImageIO.read(wallpaper);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float w = img.getWidth();
        float h = img.getHeight();
        Font base = bold();

        g.setFont(base.deriveFont(30f));
        g.setColor(new Color(255, 255, 255, 230));
        g.drawString("KT   22:47", 56f, 96f);

        g.setFont(base.deriveFont(150f));
        float clockTop = h * 0.085f;
        int lineH = g.getFontMetrics().getHeight();
        int asc = g.getFontMetrics().getAscent();
        String[] lines = { "22", "47" };
        for (int i = 0; i < lines.length; i++) {
            int tw = g.getFontMetrics().stringWidth(lines[i]);
            g.setColor(new Color(196, 240, 205, 255));
            g.drawString(lines[i], w / 2f - tw / 2f, clockTop + lineH * i + asc);
        }
        g.setFont(base.deriveFont(42f));
        String date = "12월 31일 목요일";
        int dw = g.getFontMetrics().stringWidth(date);
        g.setColor(new Color(240, 220, 225, 240));
        g.drawString(date, w / 2f - dw / 2f, clockTop + lineH * 2 + 60f);

        g.setFont(base.deriveFont(30f));
        String hint = "화면을 밀어 잠금해제";
        int hw = g.getFontMetrics().stringWidth(hint);
        g.setColor(new Color(255, 255, 255, 190));
        g.drawString(hint, w / 2f - hw / 2f, h * 0.972f);
        g.setStroke(new BasicStroke(4f));
        g.setColor(new Color(255, 255, 255, 90));
        g.drawOval((int) (w * 0.09f), (int) (h * 0.945f), 56, 56);
        g.drawOval((int) (w * 0.85f), (int) (h * 0.945f), 56, 56);
        g.dispose();
        ImageIO.write(img, "png", out);
        return out;
    }
}
