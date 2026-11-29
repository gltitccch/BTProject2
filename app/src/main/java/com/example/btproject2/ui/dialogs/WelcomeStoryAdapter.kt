package com.example.btproject2.ui.dialogs

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.google.android.material.card.MaterialCardView

/**
 * Adapter for the 3-slide visual Welcome Orientation carousel:
 * Slide 0: Blue & Pink Family Tree overview
 * Slide 1: Center TRACE button (Check a Pair & One to Everyone) + plain-English rules
 * Slide 2: Action choice (Start My Tree / Join With Code / Quick Home Tour)
 */
class WelcomeStoryAdapter(
    private val onPlantTreeClicked: () -> Unit,
    private val onJoinClanClicked: () -> Unit,
    private val onExploreFirstClicked: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        const val VIEW_TYPE_STANDARD = 0
        const val VIEW_TYPE_FORK = 1
    }

    override fun getItemCount(): Int = 3

    override fun getItemViewType(position: Int): Int {
        return if (position == 2) VIEW_TYPE_FORK else VIEW_TYPE_STANDARD
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_FORK) {
            val view = inflater.inflate(R.layout.item_welcome_slide_fork, parent, false)
            ForkViewHolder(view)
        } else {
            val view = inflater.inflate(R.layout.item_welcome_slide, parent, false)
            StandardViewHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is StandardViewHolder -> {
                if (position == 0) {
                    holder.layoutVisualTree?.visibility = View.VISIBLE
                    holder.layoutVisualTrace?.visibility = View.GONE
                    holder.tvTitle.text = "Build your family tree in minutes"
                    holder.tvTagline.text = "Start with yourself and grow upward, sideways, or downward."

                    holder.tvBullet1Icon.text = "01"
                    holder.tvBullet1Title.text = "Blue & Pink Family Circles"
                    holder.tvBullet1Desc.text = "Male relatives use Blue rings and female relatives use Pink rings. Adding a photo shows their face right on the tree."

                    holder.tvBullet2Icon.text = "02"
                    holder.tvBullet2Title.text = "Automatic Family Linking"
                    holder.tvBullet2Desc.text = "Add a parent, husband, wife, or child once — KinTrace connects both sides cleanly and checks for impossible dates."

                    holder.tvBullet3Icon.text = "03"
                    holder.tvBullet3Title.text = "Private & Saved Online"
                    holder.tvBullet3Desc.text = "Only relatives you invite can see your family tree, and exact birthdays of living members can stay hidden."
                } else if (position == 1) {
                    holder.layoutVisualTree?.visibility = View.GONE
                    holder.layoutVisualTrace?.visibility = View.VISIBLE
                    holder.tvTitle.text = "Know how any two relatives connect"
                    holder.tvTagline.text = "Tap the raised TRACE button anytime in the center bottom bar."

                    holder.tvBullet1Icon.text = "01"
                    holder.tvBullet1Title.text = "Check a Pair or One to Everyone"
                    holder.tvBullet1Desc.text = "Compare two relatives side by side, or pick one person to see how they relate to everyone else in your whole tree."

                    holder.tvBullet2Icon.text = "02"
                    holder.tvBullet2Title.text = "Plain-English Philippine Marriage Rules"
                    holder.tvBullet2Desc.text = "Clearly shows shared blood percentage and whether marriage is allowed or restricted under Philippine family rules."

                    holder.tvBullet3Icon.text = "03"
                    holder.tvBullet3Title.text = "Step-by-Step Guide Everywhere"
                    holder.tvBullet3Desc.text = "Look for the copper Guide button in the top right of every screen whenever you want a clear walkthrough."
                }
            }
            is ForkViewHolder -> {
                holder.cardPlantTree.setOnClickListener { onPlantTreeClicked() }
                holder.cardJoinClan.setOnClickListener { onJoinClanClicked() }
                holder.tvExploreFirst.setOnClickListener { onExploreFirstClicked() }
            }
        }
    }

    class StandardViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val layoutVisualTree: LinearLayout? = itemView.findViewById(R.id.layoutWelcomeVisualTree)
        val layoutVisualTrace: LinearLayout? = itemView.findViewById(R.id.layoutWelcomeVisualTrace)
        val tvTitle: TextView = itemView.findViewById(R.id.tvSlideTitle)
        val tvTagline: TextView = itemView.findViewById(R.id.tvSlideTagline)
        val tvBullet1Icon: TextView = itemView.findViewById(R.id.tvBullet1Icon)
        val tvBullet1Title: TextView = itemView.findViewById(R.id.tvBullet1Title)
        val tvBullet1Desc: TextView = itemView.findViewById(R.id.tvBullet1Desc)
        val tvBullet2Icon: TextView = itemView.findViewById(R.id.tvBullet2Icon)
        val tvBullet2Title: TextView = itemView.findViewById(R.id.tvBullet2Title)
        val tvBullet2Desc: TextView = itemView.findViewById(R.id.tvBullet2Desc)
        val tvBullet3Icon: TextView = itemView.findViewById(R.id.tvBullet3Icon)
        val tvBullet3Title: TextView = itemView.findViewById(R.id.tvBullet3Title)
        val tvBullet3Desc: TextView = itemView.findViewById(R.id.tvBullet3Desc)
    }

    class ForkViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val cardPlantTree: MaterialCardView = itemView.findViewById(R.id.cardPlantTree)
        val cardJoinClan: MaterialCardView = itemView.findViewById(R.id.cardJoinClan)
        val tvExploreFirst: TextView = itemView.findViewById(R.id.tvExploreFirst)
    }
}
