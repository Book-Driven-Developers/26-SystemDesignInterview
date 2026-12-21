// 한 키의 복제본 세 개. 응답 순서는 호출자가 지정한다.
private const val KEY = "cart:42"
private val owners = setOf('A', 'B', 'C')
private data class Cart(val version: Int, val items: Set<String>)

private class Store {
    private val replicas = owners.associateWith { mutableMapOf<String, Cart>() }

    // 응답 시점까지 도착한 쓰기만 적용. 나머지 메시지는 지연된 상태.
    fun put(key: String, value: Cart, applied: Set<Char>, w: Int): Boolean {
        require(w in 1..owners.size)
        for (node in applied) {
            val data = replicas.getValue(node)
            if (value.version > (data[key]?.version ?: -1)) data[key] = value
        }
        return applied.size >= w
    }

    fun get(key: String, order: String, r: Int, repair: Boolean = false): Cart? {
        require(r in 1..owners.size)
        val replies = order.toList().distinct().take(r)
        if (replies.size < r) error("응답 부족")
        val latest = replies.mapNotNull { replicas.getValue(it)[key] }
            .maxByOrNull { it.version } ?: return null
        if (repair) put(key, latest, replies.toSet(), 1)
        return latest
    }
}

private fun subsets(size: Int) = (0 until (1 shl owners.size)).map { mask ->
    owners.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet()
}.filter { it.size == size }

fun main() {
    val v1 = Cart(1, setOf("암벽화"))
    val v2 = Cart(2, v1.items + "테이프")
    fun initial() = Store().apply { check(put(KEY, v1, owners, 3)) }

    val store = initial()
    check(store.put(KEY, v2, setOf('A', 'B'), 2))
    for (r in 1..2) {
        val value = store.get(KEY, "CBA", r)
        println("W=2 R=$r 응답 순서 CBA → $value")
        check(value == if (r == 1) v1 else v2)
    }
    check(store.get(KEY, "C", 1) == v1)
    check(store.get(KEY, "CB", 2, repair = true) == v2)
    check(store.get(KEY, "C", 1) == v2)
    println("읽기 복구 후 C 단독 조회 → ${store.get(KEY, "C", 1)}")

    // 고정된 세 노드에서 가능한 쓰기·읽기 응답 집합을 전부 조합.
    for (w in 1..3) for (r in 1..3) {
        var stale = 0
        var total = 0
        for (writes in subsets(w)) {
            val test = initial()
            check(test.put(KEY, v2, writes, w))
            for (reads in subsets(r)) {
                val result = test.get(KEY, reads.joinToString(""), r)
                check(result == if (writes.intersect(reads).isEmpty()) v1 else v2)
                if (result == v1) stale++
                total++
            }
        }
        println("W=$w R=$r 이전 값 반환 조합 $stale/$total")
        check((stale == 0) == (w + r > owners.size))
    }

    val partial = initial()
    check(!partial.put(KEY, v2, setOf('A'), 2))
    val first = partial.get(KEY, "AB", 2)
    val next = partial.get(KEY, "BC", 2)
    println("쓰기 타임아웃 후 R=2 → AB=$first, BC=$next")
    check(first == v2 && next == v1)
    println("PASS")
}
