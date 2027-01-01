import android.app.Activity
import android.graphics.*
import android.text.*
import android.text.style.*
import android.view.*
import android.widget.*
import io.github.tiaxter.extension.whatsposed.replay.UncertainWords
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HighlightTest {
    private val words by lazy { UncertainWords::class.java.getDeclaredConstructor(
        Class.forName("io.github.tiaxter.extension.whatsposed.summary.VoiceMessages")).apply { isAccessible = true } }
    private val method by lazy { UncertainWords::class.java.declaredMethods.first { it.name == "underline" }.apply { isAccessible = true } }
    private fun instance(): Any {
        val u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return u.javaClass.getMethod("allocateInstance", Class::class.java).invoke(u, UncertainWords::class.java)
    }
    private fun highlight(v: TextView, places: List<IntRange>, t: String) { method.invoke(instance(), v, places, t) }
    private fun marks(v: TextView) = (v.text as? Spanned)?.let { s ->
        s.getSpans(0, s.length, LineBackgroundSpan::class.java).map { s.substring(s.getSpanStart(it), s.getSpanEnd(it)) } }.orEmpty()
    private fun places(t: String, vararg w: String) = w.map { x ->
        val i = t.indexOf(x); val p = t.take(i).count { !it.isWhitespace() }; p until p + x.count { !it.isWhitespace() } }

    @Test fun plainTextIsReplacedOnceAndLayoutIsTheSame() {
        val a = Robolectric.setupActivity(Activity::class.java)
        val t = "Ciao Giulia, ci vediamo a Roccasecca dopo cena."
        val v = TextView(a).apply { layoutParams = ViewGroup.LayoutParams(900, -2); text = t; measure(900 or (1 shl 30), 0) }
        val height = v.measuredHeight
        highlight(v, places(t, "Giulia,", "Roccasecca"), t)
        assertEquals(listOf("Giulia", "Roccasecca"), marks(v)); assertEquals(t, v.text.toString())
        v.measure(900 or (1 shl 30), 0); assertEquals(height, v.measuredHeight)
        val same = v.text
        highlight(v, places(t, "Giulia,", "Roccasecca"), t)
        assertEquals(listOf("Giulia", "Roccasecca"), marks(v)); assertSame(same, v.text)
        highlight(v, emptyList(), t); assertEquals(emptyList<String>(), marks(v))
    }

    @Test fun linksAndOtherSpansStay() {
        val a = Robolectric.setupActivity(Activity::class.java)
        val t = "Guarda example.com domani"
        val s = SpannableString(t).apply { setSpan(URLSpan("https://example.com"), 7, 18, 0); setSpan(BackgroundColorSpan(Color.RED), 0, 6, 0) }
        val v = TextView(a).apply { setText(s, TextView.BufferType.SPANNABLE); movementMethod = android.text.method.LinkMovementMethod.getInstance() }
        highlight(v, places(t, "domani"), t); highlight(v, places(t, "domani"), t)
        assertEquals(1, (v.text as Spanned).getSpans(0, t.length, ClickableSpan::class.java).size)
        assertEquals(listOf("domani"), marks(v))
        assertEquals(1, (v.text as Spanned).getSpans(0, t.length, BackgroundColorSpan::class.java).size); assertNotNull(v.movementMethod)
    }

    @Test fun picture() {
        val a = Robolectric.setupActivity(Activity::class.java)
        fun dp(n: Int) = (n * 3)
        fun chat(dark: Boolean) = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(14), dp(10), dp(14))
            setBackgroundColor(if (dark) 0xFF0B141A.toInt() else 0xFFEFE7DE.toInt())
            val items = listOf(
                Triple("Il treno è fermo a Roccaseca da mezz'ora e nessuno ci dice niente, credo che arriverò dopo cena.", listOf("Roccaseca", "credo che"), false),
                Triple("Senti, ho visto un appartamento a Tessaccio, luminoso, con il terrazzino. Lo cedo a Nunze se non ti interessa.", listOf("Tessaccio,", "terrazzino.", "Nunze"), true))
            for ((t, w, mine) in items) addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(12).toFloat()
                    setColor(when { dark && mine -> 0xFF005C4B; dark -> 0xFF202C33; mine -> 0xFFD9FDD3; else -> 0xFFFFFFFF }.toInt()) }
                val fg = if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
                addView(TextView(a).apply { text = "▶  ━━━━━●━━━━━━━━━━  0:0${if (mine) 7 else 6}"; setTextColor(0xFF8696A0.toInt()); textSize = 15f; setPadding(0, 0, 0, dp(8)) })
                addView(TextView(a).apply { text = t; setTextColor(fg); textSize = 16f; highlight(this, places(t, *w.toTypedArray()), t) })
            }, LinearLayout.LayoutParams(dp(300), -2).apply { bottomMargin = dp(10); gravity = if (mine) Gravity.END else Gravity.START })
        }
        val root = LinearLayout(a).apply { addView(chat(false), LinearLayout.LayoutParams(dp(370), -1)); addView(chat(true), LinearLayout.LayoutParams(dp(370), -1)) }
        root.measure(dp(740) or (1 shl 30), 0); root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888); root.draw(Canvas(b))
        File("build/out").mkdirs(); File("build/out/picture.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
