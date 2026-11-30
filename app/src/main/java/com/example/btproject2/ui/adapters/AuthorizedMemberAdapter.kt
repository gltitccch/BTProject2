package com.example.btproject2.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.TreeMember
import com.example.btproject2.utils.TreePrivacyPolicyEngine

class AuthorizedMemberAdapter(
    private val actorRole: TreePrivacyPolicyEngine.EffectiveTreeRole,
    private val currentUserId: String = "",
    private val treeProvider: () -> FamilyTree? = { null },
    private val backupStewardUidProvider: () -> String = { "" },
    private val onSetRole: ((TreeMember, String) -> Unit)? = null,
    private val onSetBackupSteward: ((TreeMember) -> Unit)? = null,
    private val onTransferOwnership: ((TreeMember) -> Unit)? = null,
    private val onRemoveMember: ((TreeMember) -> Unit)? = null,
    private val onRoleClick: (TreeMember) -> Unit = {}
) : RecyclerView.Adapter<AuthorizedMemberAdapter.ViewHolder>() {

    private val items = mutableListOf<TreeMember>()
    private var expandedMemberKey: String? = null

    fun submitList(members: List<TreeMember>) {
        items.clear()
        items.addAll(members)
        if (expandedMemberKey != null && items.none { memberKey(it) == expandedMemberKey }) {
            expandedMemberKey = null
        }
        notifyDataSetChanged()
    }

    private fun memberKey(member: TreeMember): String {
        return member.id.ifBlank { "${member.treeId}_${member.userId}_${member.userEmail}" }
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_authorized_member, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val member = items[position]
        val key = memberKey(member)
        val isExpanded = (expandedMemberKey == key)
        val tree = treeProvider()
        val canManageThisMember = TreePrivacyPolicyEngine.canManageTargetMember(actorRole, member, tree)
        val isSteward = backupStewardUidProvider().isNotBlank() &&
            backupStewardUidProvider() == member.userId

        holder.bind(
            position = position,
            member = member,
            canManage = canManageThisMember,
            isPrimaryOwnerActor = actorRole == TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER,
            isSteward = isSteward,
            currentUserId = currentUserId,
            tree = tree,
            isExpanded = isExpanded,
            onToggleExpand = {
                expandedMemberKey = if (expandedMemberKey == key) null else key
                notifyDataSetChanged()
            },
            onSetRole = { targetMember, newRole ->
                expandedMemberKey = null
                notifyDataSetChanged()
                if (onSetRole != null) onSetRole.invoke(targetMember, newRole) else onRoleClick(targetMember)
            },
            onSetSteward = { targetMember ->
                expandedMemberKey = null
                notifyDataSetChanged()
                onSetBackupSteward?.invoke(targetMember)
            },
            onTransferOwner = { targetMember ->
                expandedMemberKey = null
                notifyDataSetChanged()
                onTransferOwnership?.invoke(targetMember)
            },
            onRemoveMember = { targetMember ->
                expandedMemberKey = null
                notifyDataSetChanged()
                if (onRemoveMember != null) onRemoveMember.invoke(targetMember) else onRoleClick(targetMember)
            }
        )
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val viewHairline: View? = view.findViewById(R.id.viewMemberHairline)
        private val rowMemberHeader: View? = view.findViewById(R.id.rowMemberHeader)
        private val tvAvatar: TextView = view.findViewById(R.id.tvMemberAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvMemberName)
        private val tvEmail: TextView = view.findViewById(R.id.tvMemberEmail)
        private val tvRole: TextView = view.findViewById(R.id.tvMemberRole)
        private val layoutInlineMemberActions: View? = view.findViewById(R.id.layoutInlineMemberActions)
        private val btnInlineSetEditor: Button? = view.findViewById(R.id.btnInlineSetEditor)
        private val btnInlineSetViewer: Button? = view.findViewById(R.id.btnInlineSetViewer)
        private val btnInlineBackupSteward: Button? = view.findViewById(R.id.btnInlineBackupSteward)
        private val btnInlineTransferOwner: Button? = view.findViewById(R.id.btnInlineTransferOwner)
        private val btnInlineRemoveMember: Button? = view.findViewById(R.id.btnInlineRemoveMember)

        fun bind(
            position: Int,
            member: TreeMember,
            canManage: Boolean,
            isPrimaryOwnerActor: Boolean,
            isSteward: Boolean,
            currentUserId: String,
            tree: FamilyTree?,
            isExpanded: Boolean,
            onToggleExpand: () -> Unit,
            onSetRole: (TreeMember, String) -> Unit,
            onSetSteward: (TreeMember) -> Unit,
            onTransferOwner: (TreeMember) -> Unit,
            onRemoveMember: (TreeMember) -> Unit
        ) {
            val context = itemView.context
            viewHairline?.visibility = if (position == 0) View.GONE else View.VISIBLE

            val cleanName = member.userName.ifBlank { member.userEmail.substringBefore("@").ifBlank { "Relative" } }
            val parts = cleanName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val monogram = when {
                parts.size >= 2 -> "${parts.first().first().uppercaseChar()}${parts.last().first().uppercaseChar()}"
                parts.size == 1 -> parts.first().take(2).uppercase()
                else -> "R"
            }
            tvAvatar.text = monogram
            tvName.text = if (currentUserId.isNotBlank() && member.userId == currentUserId) {
                "$cleanName (You)"
            } else {
                cleanName
            }

            val baseEmail = member.userEmail.ifBlank { "Tree member" }
            tvEmail.text = if (isSteward) "$baseEmail · Backup Steward" else baseEmail

            val isProtectedOwner = member.role.equals("Owner", ignoreCase = true) ||
                (tree != null && (tree.ownerId == member.userId || tree.coOwnerIds.contains(member.userId)))
            val displayRole = when {
                isProtectedOwner -> if (tree != null && tree.coOwnerIds.contains(member.userId) && tree.ownerId != member.userId) "Co-Owner" else "Owner"
                member.role.equals("Editor", ignoreCase = true) -> "Editor"
                else -> "Viewer"
            }

            tvRole.text = if (canManage) {
                "$displayRole ${if (isExpanded) "▴" else "▾"}"
            } else {
                displayRole
            }
            tvRole.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isProtectedOwner) R.color.pillar_accent else R.color.pillar_ink_2
                )
            )

            if (canManage) {
                layoutInlineMemberActions?.visibility = if (isExpanded) View.VISIBLE else View.GONE

                val isEditorRole = member.role.equals("Editor", ignoreCase = true)
                btnInlineSetEditor?.setBackgroundResource(
                    if (isEditorRole) R.drawable.bg_pillar_btn_primary else R.drawable.bg_pillar_btn_secondary
                )
                btnInlineSetEditor?.setTextColor(
                    ContextCompat.getColor(context, if (isEditorRole) R.color.pillar_accent_fg else R.color.pillar_ink)
                )
                btnInlineSetViewer?.setBackgroundResource(
                    if (!isEditorRole) R.drawable.bg_pillar_btn_primary else R.drawable.bg_pillar_btn_secondary
                )
                btnInlineSetViewer?.setTextColor(
                    ContextCompat.getColor(context, if (!isEditorRole) R.color.pillar_accent_fg else R.color.pillar_ink)
                )

                btnInlineBackupSteward?.text = if (isSteward) "Steward Set ✓" else "Backup Steward"
                btnInlineBackupSteward?.setBackgroundResource(
                    if (isSteward) R.drawable.bg_pillar_btn_sage else R.drawable.bg_pillar_btn_secondary
                )
                btnInlineBackupSteward?.setTextColor(
                    ContextCompat.getColor(context, if (isSteward) R.color.pillar_accent_fg else R.color.pillar_ink)
                )

                btnInlineTransferOwner?.visibility = if (isPrimaryOwnerActor) View.VISIBLE else View.GONE

                rowMemberHeader?.setOnClickListener { onToggleExpand() }
                btnInlineSetEditor?.setOnClickListener {
                    if (!isEditorRole) onSetRole(member, "Editor") else onToggleExpand()
                }
                btnInlineSetViewer?.setOnClickListener {
                    if (isEditorRole) onSetRole(member, "Viewer") else onToggleExpand()
                }
                btnInlineBackupSteward?.setOnClickListener { onSetSteward(member) }
                btnInlineTransferOwner?.setOnClickListener { onTransferOwner(member) }
                btnInlineRemoveMember?.setOnClickListener { onRemoveMember(member) }
            } else {
                layoutInlineMemberActions?.visibility = View.GONE
                rowMemberHeader?.setOnClickListener(null)
                rowMemberHeader?.isClickable = false
            }
        }
    }
}
