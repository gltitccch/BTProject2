package com.example.btproject2.models

data class BloodlineRoute(
    val peakAncestor: Person,
    val pathFromA: List<Person>,
    val pathFromB: List<Person>,
    val distanceA: Int,
    val distanceB: Int,
    val degreeOfConsanguinity: Int,
    val bloodContributionPercentage: Double,
    val lineageSide: String,
    val relationshipLabel: String,
    val isLineal: Boolean
)

data class InspectedNodeEvidence(
    val person: Person,
    val kinshipToPersonA: String,
    val bloodShareFromA: Double,
    val lineageSide: String,
    val connectedPartnerNote: String? = null,
    val missingParentWarning: String? = null,
    val secondaryBridgeNote: String? = null,
    val isPeakAncestor: Boolean = false
)

data class SecondaryRelationshipLink(
    val relationshipLabel: String,
    val category: String,
    val legalArticle: String = "N/A",
    val isMarriageProhibited: Boolean = false,
    val explanation: String = ""
)

data class TraceResult(
    val personA: Person,
    val personB: Person,
    val isRelated: Boolean,
    val relationshipType: String,
    val relationshipCategory: String,
    val degreeOfConsanguinity: Int,
    val commonAncestor: Person?,
    val pathFromA: List<Person>,
    val pathFromB: List<Person>,
    val explanation: String,
    val distanceA: Int,
    val distanceB: Int,
    val legalStatus: String = "No Consanguinity Impediment",
    val legalArticle: String = "N/A",
    val isMarriageProhibited: Boolean = false,
    val legalDescription: String = "No biological relationship found.",
    val commonAncestors: List<Person> = listOfNotNull(commonAncestor),
    val bloodlineSubtype: String = "",
    val isBiologicalBloodRelated: Boolean = false,
    val sharedBloodPercentage: Double = 0.0,
    val lineageSide: String = "",
    val confidenceScore: Int = 100,
    val confidenceSummary: String = "",
    val missingParentHints: List<String> = emptyList(),
    val allBloodlineRoutes: List<BloodlineRoute> = emptyList(),
    val inspectedNodes: List<InspectedNodeEvidence> = emptyList(),
    val sharedDescendants: List<Person> = emptyList(),
    val compoundRoles: List<String> = emptyList(),
    val isDisconnectedBranch: Boolean = false,
    val disconnectedBranchNote: String = "",
    val brokenLinkWarnings: List<String> = emptyList(),
    val secondaryRelationships: List<SecondaryRelationshipLink> = emptyList()
) {
    /**
     * Formatted display label for all co-equal nearest common ancestors (MRCAs).
     * When two people share both ancestral parents/grandparents at the same minimum distance,
     * both names are shown together (e.g., "Arthur Malone & Beatrice Hayes").
     */
    val commonAncestorDisplayName: String
        get() = when {
            commonAncestors.size >= 2 -> commonAncestors.joinToString(" & ") { "${it.firstName} ${it.lastName}".trim() }
            commonAncestors.size == 1 -> "${commonAncestors[0].firstName} ${commonAncestors[0].lastName}".trim()
            commonAncestor != null -> "${commonAncestor.firstName} ${commonAncestor.lastName}".trim()
            else -> ""
        }
}
