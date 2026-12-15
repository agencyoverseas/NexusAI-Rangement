package fr.nexusai.rangement

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Couleurs de l'interface (noir + violet/magenta, comme la maquette). */
object Couleurs {
    const val FOND = 0xFF0A0A0C.toInt()
    const val CARTE = 0xFF17171A.toInt()
    const val BORD = 0xFF26262B.toInt()
    const val MAGENTA = 0xFFB517C7.toInt()
    const val ROSE = 0xFFE24BD8.toInt()
    const val VIOLET = 0xFF7A1F8C.toInt()
    const val LILAS = 0xFFF2A6EC.toInt()
    const val TEXTE = 0xFFF2F2F4.toInt()
    const val GRIS = 0xFF9A9AA3.toInt()
    const val VERT = 0xFF34C76F.toInt()
    const val ROUGE = 0xFFE5484D.toInt()
    val SERIE = intArrayOf(MAGENTA, ROSE, VIOLET, LILAS, 0xFF5A5A66.toInt())
}

/** Base : une animation 0 → 1 au premier affichage. */
abstract class GraphiqueAnime(ctx: Context) : View(ctx) {
    protected var avancement = 0f
    private var lance = false
    protected val d = ctx.resources.displayMetrics.density

    fun animer() {
        if (lance) return
        lance = true
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener { avancement = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animer() }
}

/** Anneau de répartition (style « Traffic Sources »). */
class Anneau(ctx: Context) : GraphiqueAnime(ctx) {
    var valeurs: List<Long> = emptyList()
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }

    override fun onMeasure(w: Int, h: Int) {
        val s = (130 * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val total = valeurs.sum().toFloat()
        val ep = 22 * d
        p.strokeWidth = ep
        val r = RectF(ep / 2, ep / 2, width - ep / 2, height - ep / 2)
        p.color = Couleurs.BORD
        c.drawArc(r, 0f, 360f, false, p)
        if (total <= 0f) return
        var debut = -90f
        valeurs.forEachIndexed { i, v ->
            val angle = 360f * v / total * avancement
            p.color = Couleurs.SERIE[i % Couleurs.SERIE.size]
            c.drawArc(r, debut, angle, false, p)
            debut += angle
        }
    }
}

/** Barres verticales (style « Engagement Overview »), une étiquette sous chaque barre. */
class Barres(ctx: Context) : GraphiqueAnime(ctx) {
    var donnees: List<Pair<String, Int>> = emptyList()
        set(v) { field = v; requestLayout(); invalidate() }
    private val pb = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Couleurs.GRIS; textAlign = Paint.Align.CENTER }
    private val pv = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Couleurs.TEXTE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (190 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        if (donnees.isEmpty()) return
        pt.textSize = 9.5f * d; pv.textSize = 10f * d
        val max = (donnees.maxOf { it.second }).coerceAtLeast(1)
        val bas = height - 34 * d
        val haut = 16 * d
        val pas = width.toFloat() / donnees.size
        val larg = (pas * 0.55f).coerceAtMost(28 * d)
        donnees.forEachIndexed { i, (nom, n) ->
            val cx = pas * i + pas / 2
            val hb = (bas - haut) * n / max * avancement
            pb.shader = LinearGradient(0f, bas - hb, 0f, bas, Couleurs.ROSE, Couleurs.VIOLET, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(cx - larg / 2, bas - hb, cx + larg / 2, bas), 4 * d, 4 * d, pb)
            c.drawText(n.toString(), cx, bas - hb - 4 * d, pv)
            // étiquette sur deux lignes si besoin
            val mots = nom.split(" ")
            if (mots.size > 1 && nom.length > 7) {
                c.drawText(mots[0], cx, bas + 14 * d, pt)
                c.drawText(mots.drop(1).joinToString(" ").take(9), cx, bas + 26 * d, pt)
            } else {
                c.drawText(nom.take(9), cx, bas + 16 * d, pt)
            }
        }
    }
}

/** Courbe pleine (style « Audience Growth »). */
class Courbe(ctx: Context) : GraphiqueAnime(ctx) {
    var points: List<Float> = emptyList()
        set(v) { field = v; invalidate() }
    var etiquettes: List<String> = emptyList()
    private val pl = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Couleurs.ROSE }
    private val pf = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Couleurs.BORD }
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Couleurs.GRIS }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (150 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        pl.strokeWidth = 2.5f * d; pt.textSize = 9f * d
        val bas = height - 18 * d
        for (i in 0..3) c.drawLine(0f, bas * i / 3f, width.toFloat(), bas * i / 3f, pg)
        if (points.size < 2) {
            pt.textAlign = Paint.Align.CENTER
            c.drawText("Pas encore assez de rangements", width / 2f, bas / 2, pt)
            return
        }
        val max = points.max().coerceAtLeast(1f)
        val pas = width.toFloat() / (points.size - 1)
        val chemin = Path()
        points.forEachIndexed { i, v ->
            val x = pas * i
            val y = bas - (bas - 8 * d) * (v / max) * avancement
            if (i == 0) chemin.moveTo(x, y) else chemin.lineTo(x, y)
        }
        val plein = Path(chemin).apply { lineTo(width.toFloat(), bas); lineTo(0f, bas); close() }
        pf.shader = LinearGradient(0f, 0f, 0f, bas, 0x99B517C7.toInt(), 0x10B517C7, Shader.TileMode.CLAMP)
        c.drawPath(plein, pf)
        c.drawPath(chemin, pl)
        pt.textAlign = Paint.Align.LEFT
        if (etiquettes.isNotEmpty()) c.drawText(etiquettes.first(), 0f, height - 4 * d, pt)
        pt.textAlign = Paint.Align.RIGHT
        if (etiquettes.size > 1) c.drawText(etiquettes.last(), width.toFloat(), height - 4 * d, pt)
    }
}

/** Anneau de progression pendant l'analyse. */
class AnneauProgression(ctx: Context, private val tailleDp: Int = 150) : View(ctx) {
    var pourcent = 0f
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Couleurs.TEXTE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun onMeasure(w: Int, h: Int) {
        val s = (tailleDp * d).toInt(); setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val ep = 12 * d * tailleDp / 150f
        p.strokeWidth = ep
        val r = RectF(ep, ep, width - ep, height - ep)
        p.shader = null; p.color = Couleurs.BORD
        c.drawArc(r, 0f, 360f, false, p)
        p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Couleurs.MAGENTA, Couleurs.ROSE, Shader.TileMode.CLAMP)
        c.drawArc(r, -90f, 360f * pourcent / 100f, false, p)
        pt.textSize = 30 * d * tailleDp / 150f
        c.drawText("${pourcent.toInt()}%", width / 2f, height / 2f + pt.textSize / 3f, pt)
    }
}

/** Logo carré magenta avec le monogramme N. */
class LogoN(ctx: Context, private val tailleDp: Int = 40, private val dore: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val pf = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pn = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun onMeasure(w: Int, h: Int) {
        val s = (tailleDp * d).toInt(); setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        if (dore) {
            pf.style = Paint.Style.STROKE; pf.strokeWidth = 1.6f * d; pf.color = 0xFFD4AF37.toInt()
            c.drawCircle(w / 2, w / 2, w / 2 - 2 * d, pf)
            pn.color = 0xFFD4AF37.toInt()
        } else {
            pf.style = Paint.Style.FILL
            pf.shader = LinearGradient(0f, 0f, w, w, Couleurs.ROSE, Couleurs.MAGENTA, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(0f, 0f, w, w), 9 * d, 9 * d, pf)
            pn.color = 0xFFFFFFFF.toInt()
        }
        pn.textSize = w * 0.56f
        c.drawText("N", w / 2, w / 2 + pn.textSize * 0.36f, pn)
    }
}

/** Icônes au trait (dessinées, pas d'emoji), sur une grille de 24. */
class Icone(ctx: Context, private val chemin: String, private val couleur: Int, private val tailleDp: Int = 24) : View(ctx) {
    companion object {
        const val ACCUEIL = "M3 11L12 4L21 11V20H15V14H9V20H3Z"
        const val ETOILE = "M12 3l2.2 5.8L20 11l-5.8 2.2L12 19l-2.2-5.8L4 11l5.8-2.2z"
        const val APPLIS = "M4 4h7v7h-7zM13 4h7v7h-7zM4 13h7v7h-7zM13 13h7v7h-7z"
        const val DOSSIER = "M3 6H9L11 8H21V19H3Z"
        const val MENU = "M4 7h16M4 12h16M4 17h16"
        const val RANGER = "M4 4H20V10H4ZM4 14H20V20H4ZM10 7H14M10 17H14"
        const val ECLAIR = "M13 3L5 14H12L11 21L19 10H12Z"
        const val DOUBLONS = "M8 8H20V20H8ZM4 4H16V8M4 4V16H8"
        const val RETOUR = "M15 5l-7 7 7 7"
    }
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val forme: Path = analyser(chemin)

    /** Mini lecteur de tracé SVG (M L H V Z, absolus et relatifs). */
    private fun analyser(s: String): Path {
        val p = Path()
        val jetons = Regex("[MLHVZmlhvz]|-?[0-9]*\\.?[0-9]+").findAll(s).map { it.value }.toList()
        var i = 0; var x = 0f; var y = 0f; var cmd = 'M'; var x0 = 0f; var y0 = 0f
        fun nb(): Float = jetons[i++].toFloat()
        while (i < jetons.size) {
            val j = jetons[i]
            if (j[0].isLetter()) { cmd = j[0]; i++; if (cmd == 'Z' || cmd == 'z') { p.close(); x = x0; y = y0 }; continue }
            when (cmd) {
                'M' -> { x = nb(); y = nb(); p.moveTo(x, y); x0 = x; y0 = y; cmd = 'L' }
                'm' -> { x += nb(); y += nb(); p.moveTo(x, y); x0 = x; y0 = y; cmd = 'l' }
                'L' -> { x = nb(); y = nb(); p.lineTo(x, y) }
                'l' -> { x += nb(); y += nb(); p.lineTo(x, y) }
                'H' -> { x = nb(); p.lineTo(x, y) }
                'h' -> { x += nb(); p.lineTo(x, y) }
                'V' -> { y = nb(); p.lineTo(x, y) }
                'v' -> { y += nb(); p.lineTo(x, y) }
                else -> i++
            }
        }
        return p
    }

    override fun onMeasure(w: Int, h: Int) { val s = (tailleDp * d).toInt(); setMeasuredDimension(s, s) }

    override fun onDraw(c: Canvas) {
        p.color = couleur
        val e = width / 24f
        c.save(); c.scale(e, e)
        c.drawPath(forme, p)
        c.restore()
    }
}
