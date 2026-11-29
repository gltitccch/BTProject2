package com.example.btproject2.engine

import com.example.btproject2.models.Person

class AncestorFinder {

    fun findAncestors(
        personId: String,
        personMap: Map<String, Person>,
        maxDepth: Int = BloodlineStateEngine.MAX_GENERATION_DEPTH
    ): Map<String, Pair<Int, List<Person>>> {
        return BloodlineStateEngine.findNearestBiologicalAncestors(
            personId = personId,
            personMap = personMap,
            maxDepth = maxDepth
        )
    }
}
