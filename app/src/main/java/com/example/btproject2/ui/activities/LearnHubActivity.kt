package com.example.btproject2.ui.activities

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.ui.dialogs.JoinKinClashDialog
import com.example.btproject2.ui.navigation.FloatingNavigationCoordinator
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.NetworkStateMonitor
import com.example.btproject2.utils.TreePreferences

/**
 * Pure UI/UX Hub for Pillar 4 (`Learn`):
 * Unites Style C Blood Halving Cascade, 3D-Flipping Filipino Kamag-anak Lexicon Card
 * (backed directly by EducationalContentRepository), KinAcademy, RelationshipTypesActivity,
 * and KinClash Host/Join entrypoints.
 */
class LearnHubActivity : AppCompatActivity() {

    private var treeId: String = ""
    private var lexiconTerms: List<EducationalContentRepository.KamagAnakTerm> = emptyList()
    private var lexIdx = 0
    private var isFlipped = false
    private var isAnimatingFlip = false
    private var liveDotAnimator: AnimatorSet? = null

    private lateinit var cardFront: LinearLayout
    private lateinit var cardBack: LinearLayout
    private lateinit var tvLexFrontCount: TextView
    private lateinit var tvLexFrontTerm: TextView
    private lateinit var tvLexFrontSub: TextView
    private lateinit var tvLexBackHeader: TextView
    private lateinit var tvLexBackDef: TextView
    private lateinit var tvKinClashTreeSub: TextView

    private val networkListener: (NetworkStateMonitor.NetworkState) -> Unit = { state ->
        FloatingNavigationCoordinator.updateNetworkState(this, state) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_learn_hub)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)

        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutLearnHubContent))
        AdaptiveLayoutHelper.applySafeSystemBarInsets(
            findViewById(R.id.layoutLearnHubContent),
            findViewById(R.id.containerFloatingNav),
            extraTopDp = 8,
            extraBottomDp = 10
        )

        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.LEARN,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourLearnHub)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.LEARN_HUB
            )
        }

        lexiconTerms = EducationalContentRepository.getKamagAnakDictionary()

        cardFront = findViewById(R.id.cardLexiconFront)
        cardBack = findViewById(R.id.cardLexiconBack)
        tvLexFrontCount = findViewById(R.id.tvLexFrontCount)
        tvLexFrontTerm = findViewById(R.id.tvLexFrontTerm)
        tvLexFrontSub = findViewById(R.id.tvLexFrontSub)
        tvLexBackHeader = findViewById(R.id.tvLexBackHeader)
        tvLexBackDef = findViewById(R.id.tvLexBackDef)

        tvKinClashTreeSub = findViewById(R.id.tvKinClashTreeSub)

        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvLearnHubTitle), tvLexFrontTerm)

        val camDist = 8000f * resources.displayMetrics.density
        cardFront.cameraDistance = camDist
        cardBack.cameraDistance = camDist

        bindLexiconTerm()

        findViewById<View>(R.id.layoutLexiconFlipScene).setOnClickListener { toggleFlip() }
        findViewById<View>(R.id.btnNextLexiconTerm).setOnClickListener { advanceLexiconTerm() }
        findViewById<View>(R.id.btnLexBackNext).setOnClickListener { advanceLexiconTerm() }

        findViewById<View>(R.id.cardOpenKinAcademy).setOnClickListener {
            startActivity(Intent(this, KinAcademyActivity::class.java))
        }
        findViewById<View>(R.id.cardOpenDegreeGuide).setOnClickListener {
            startActivity(Intent(this, RelationshipTypesActivity::class.java))
        }

        findViewById<View>(R.id.btnHostKinClash).setOnClickListener {
            val intent = Intent(this, ReunionHostActivity::class.java).apply {
                val activeId = TreePreferences.getActiveTreeId(this@LearnHubActivity).ifEmpty { treeId }
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.btnJoinKinClash).setOnClickListener {
            JoinKinClashDialog.show(supportFragmentManager) { pin, nickname ->
                val intent = Intent(this, ReunionPlayerActivity::class.java).apply {
                    putExtra("PIN", pin)
                    putExtra("NICKNAME", nickname)
                }
                startActivity(intent)
            }
        }

        updateKinClashSubtitle()
    }

    override fun onStart() {
        super.onStart()
        NetworkStateMonitor.startMonitoring(this)
        NetworkStateMonitor.addListener(networkListener)
        startLivePulse()
    }

    override fun onResume() {
        super.onResume()
        treeId = TreePreferences.getActiveTreeId(this).ifEmpty { treeId }
        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.LEARN,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourLearnHub)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.LEARN_HUB
            )
        }
        updateKinClashSubtitle()
    }

    override fun onStop() {
        liveDotAnimator?.cancel()
        liveDotAnimator = null
        super.onStop()
    }

    override fun onDestroy() {
        liveDotAnimator?.cancel()
        liveDotAnimator = null
        NetworkStateMonitor.removeListener(networkListener)
        super.onDestroy()
    }

    private fun updateKinClashSubtitle() {
        val activeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family" }
        tvKinClashTreeSub.text = "Auto-generated from your $activeName tree"
    }

    private fun startLivePulse() {
        liveDotAnimator?.cancel()
        val dot = findViewById<View?>(R.id.viewLearnLiveDot) ?: return
        val sx = ObjectAnimator.ofFloat(dot, View.SCALE_X, 1f, 1.38f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1000L
        }
        val sy = ObjectAnimator.ofFloat(dot, View.SCALE_Y, 1f, 1.38f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1000L
        }
        liveDotAnimator = AnimatorSet().apply {
            interpolator = DecelerateInterpolator()
            playTogether(sx, sy)
            start()
        }
    }

    private fun bindLexiconTerm() {
        if (lexiconTerms.isEmpty()) return
        val term = lexiconTerms[lexIdx]
        tvLexFrontCount.text = "WORD ${lexIdx + 1} OF ${lexiconTerms.size} · TAP TO FLIP"
        tvLexFrontTerm.text = term.tagalogTerm
        tvLexFrontSub.text = "${term.englishTranslation} · ${term.civilDegree}"
        tvLexBackHeader.text = "${term.tagalogTerm.uppercase()} · EXPLAINED"
        tvLexBackDef.text = "${term.definition} (${term.practicalExample})"
    }

    private fun advanceLexiconTerm() {
        if (lexiconTerms.isEmpty() || isAnimatingFlip) return
        lexIdx = (lexIdx + 1) % lexiconTerms.size
        bindLexiconTerm()
        if (isFlipped) {
            toggleFlip()
        }
    }

    private fun toggleFlip() {
        if (isAnimatingFlip) return
        isAnimatingFlip = true
        val outgoing: View = if (isFlipped) cardBack else cardFront
        val incoming: View = if (isFlipped) cardFront else cardBack

        outgoing.animate()
            .rotationY(90f)
            .setDuration(170L)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    outgoing.animate().setListener(null)
                    outgoing.visibility = View.GONE
                    outgoing.rotationY = 0f

                    incoming.rotationY = -90f
                    incoming.visibility = View.VISIBLE
                    incoming.animate()
                        .rotationY(0f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator())
                        .setListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(anim: Animator) {
                                incoming.animate().setListener(null)
                                isFlipped = !isFlipped
                                isAnimatingFlip = false
                            }
                        })
                        .start()
                }
            })
            .start()
    }
}
