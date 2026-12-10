package com.github.mytv.box.sync

import kotlinx.serialization.json.JsonElement

// ---------------------------------------------------------------------------------------------
// 三方合并（设计稿 S23「合并」）：上次同步的快照（base）、本机、云端。
// - 同一条记录取改动时间更新的一边；播放进度也一样，取更新时间较晚的那一次，不取更大的位置（重看时位置会变小）。
// - 设置逐键合并（每个键一条记录）。
// - 只有「删除对修改」「两边改成不同的值」而且分区是 [MergePolicy.AskOnConflict]（配置、设置）时记为冲突；
//   收藏、进度这些按条目合并，不会产生冲突。
// - 墓碑保留 90 天，过期的在合并结果里丢掉。
// 和 myMusic 的差别：myMusic 以整张歌单为单位合并；myBox 的数据大多是独立条目，按条目合并，冲突少得多。
// 全是纯函数，单元测试直接覆盖。
// ---------------------------------------------------------------------------------------------

/** 一次合并的结果。[merged] 是要上传的分区（冲突的键先放本机的值，反正有冲突时不上传）。 */
data class MergeResult(
    val merged: Map<String, Map<String, SyncRecord>>,
    val conflicts: List<SyncConflict>,
) {
    fun conflictKeys(section: SyncSection): Set<String> = conflicts.filter { it.section == section }.map { it.key }.toSet()
}

/** 第一次连上已有数据的账号时的三种选择（设计稿 S23「云端已经有数据了」）。 */
enum class InitialStrategy(val label: String) {
    Merge("两边合在一起"),
    UseRemote("用云端的替换这台"),
    UseLocal("用这台的覆盖云端"),
}

/** 本机一条记录：内容 + 本身带的时间（历史的观看时间、收藏的添加时间；没有就是 null）。 */
data class LocalItem(val data: JsonElement, val at: Long? = null)

object SyncMerge {

    private sealed interface Outcome {
        data class Take(val record: SyncRecord?) : Outcome
        data object Conflict : Outcome
    }

    /** 两条记录状态是否一样：都不在（缺失或墓碑），或都在且内容相同。 */
    fun sameState(a: SyncRecord?, b: SyncRecord?): Boolean = when {
        !a.present && !b.present -> true
        a.present && b.present -> a!!.data == b!!.data
        else -> false
    }

    /**
     * 新的一边。时间相同的时候按设备、内容比较，结果和比较顺序无关，各台设备算出来一样。
     */
    fun latest(vararg candidates: SyncRecord?): SyncRecord? = candidates.filterNotNull().maxWithOrNull(
        compareBy<SyncRecord> { it.effectiveAt }
            .thenBy { if (it.deleted) 0 else 1 }
            .thenBy { it.by.orEmpty() }
            .thenBy { it.data?.toString().orEmpty() },
    )

    private fun mergeRecord(base: SyncRecord?, local: SyncRecord?, remote: SyncRecord?, policy: MergePolicy, initial: Boolean): Outcome {
        val localChanged = !sameState(base, local)
        val remoteChanged = !sameState(base, remote)
        return when {
            !localChanged && !remoteChanged -> Outcome.Take(latest(local, remote, base))
            localChanged && !remoteChanged -> Outcome.Take(local)
            !localChanged -> Outcome.Take(remote)
            sameState(local, remote) -> Outcome.Take(latest(local, remote))
            // 第一次合并没有上次的快照，分不出谁改了谁，按时间取新的（设置、配置也一样）
            policy == MergePolicy.LatestWins || initial -> Outcome.Take(latest(local, remote))
            else -> Outcome.Conflict
        }
    }

    /**
     * 合并。[base] 为 null 表示这个账号第一次合并（「两边合在一起」）。[enabled] 之外的分区原样保留云端的，
     * 这台设备关掉了某一类同步，不能把别的设备的数据冲掉。
     */
    fun merge(
        base: SyncSections?,
        local: SyncSections,
        remote: SyncSections,
        enabled: Set<SyncSection>,
        now: Long,
    ): MergeResult {
        val initial = base == null
        val out = LinkedHashMap<String, Map<String, SyncRecord>>()
        val conflicts = ArrayList<SyncConflict>()
        // 不认识的分区（更新版本写的）原样带上
        remote.forEach { (k, v) -> if (SyncSection.of(k) == null) out[k] = v }
        for (section in SyncSection.entries) {
            val r = remote[section.key].orEmpty()
            if (section !in enabled) {
                if (r.isNotEmpty()) out[section.key] = prune(r, now)
                continue
            }
            val b = base?.get(section.key).orEmpty()
            val l = local[section.key].orEmpty()
            val records = LinkedHashMap<String, SyncRecord>()
            for (key in (l.keys + r.keys + b.keys)) {
                when (val o = mergeRecord(b[key], l[key], r[key], section.policy, initial)) {
                    is Outcome.Take -> o.record?.let { records[key] = it }
                    Outcome.Conflict -> {
                        conflicts += SyncConflict(section, key, l[key], r[key])
                        (l[key] ?: b[key])?.let { records[key] = it }
                    }
                }
            }
            val pruned = prune(records, now)
            out[section.key] = if (section == SyncSection.History) capHistory(pruned) else pruned
        }
        return MergeResult(out, conflicts)
    }

    /**
     * 有冲突、不上传时下次合并用的快照：没冲突的键取云端的（已经下载应用了），冲突的键保留原来的快照，
     * 下次合并还能认出同一个冲突，直到有人处理。
     */
    fun baseWhileBlocked(base: SyncSections?, remote: SyncSections, conflicts: List<SyncConflict>): SyncSections {
        val out = remote.mapValues { it.value.toMutableMap() }.toMutableMap()
        for (c in conflicts) {
            val section = out.getOrPut(c.section.key) { LinkedHashMap() }
            val old = base?.get(c.section.key)?.get(c.key)
            if (old != null) section[c.key] = old else section.remove(c.key)
        }
        return out
    }

    /** 丢掉过期的墓碑（删除超过 90 天）。 */
    fun prune(records: Map<String, SyncRecord>, now: Long): Map<String, SyncRecord> =
        records.filterValues { r -> r.deletedAt == null || now - r.deletedAt < SyncDocument.TOMBSTONE_TTL_MS }

    /** 历史只留最近 [SyncDocument.HISTORY_CAP] 条（墓碑不算数，按各自的期限过期）。 */
    fun capHistory(records: Map<String, SyncRecord>): Map<String, SyncRecord> {
        val live = records.filterValues { !it.deleted }
        if (live.size <= SyncDocument.HISTORY_CAP) return records
        val keep = live.entries.sortedByDescending { it.value.updatedAt }.take(SyncDocument.HISTORY_CAP).map { it.key }.toSet()
        return records.filter { (k, v) -> v.deleted || k in keep }
    }

    /** 合并用的「本机」：本机看到过的（影子）盖在上次的快照上；本机从没有过的条目（没刮削到、超出历史上限）算没改。 */
    fun localView(base: SyncSections?, shadow: SyncSections, enabled: Set<SyncSection>): SyncSections =
        enabled.associate { s ->
            val b = base?.get(s.key).orEmpty()
            val sh = shadow[s.key].orEmpty()
            s.key to (b + sh)
        }

    // ------------------------------------------------------------------------------------ 影子

    /**
     * 记下本机的改动。[shadow] 是上次看到的本机状态（带每条的改动时间），[current] 是现在的数据：
     * 内容变了的记一个新时间（条目自带的时间更新就用它，否则用 [now]），不见了的写墓碑。
     * [shadow] 为 null 表示第一次看这个分区：和 [base] 一样的沿用快照的时间，其余用条目自带的时间，没有就记 0
     * （说不清什么时候改的，合并时让位给有时间的一边）。
     * [trimmed] 判断一条不见了的记录是不是被本机的条数上限挤掉的（历史），那种不写墓碑。
     */
    fun scan(
        shadow: Map<String, SyncRecord>?,
        current: Map<String, LocalItem>,
        base: Map<String, SyncRecord>?,
        now: Long,
        deviceId: String,
        trimmed: (String, SyncRecord) -> Boolean = { _, _ -> false },
    ): Map<String, SyncRecord> {
        val seeding = shadow == null
        val out = LinkedHashMap(shadow.orEmpty())
        for ((key, item) in current) {
            val old = out[key]
            if (old.present && old!!.data == item.data) continue
            if (seeding) {
                val b = base?.get(key)
                out[key] = if (b.present && b!!.data == item.data) b else SyncRecord(updatedAt = item.at ?: 0, data = item.data, by = deviceId)
                continue
            }
            val at = item.at?.takeIf { old == null || it > old.effectiveAt } ?: now
            out[key] = SyncRecord(updatedAt = at, data = item.data, by = deviceId)
        }
        for ((key, old) in out.entries.toList()) {
            if (key in current || old.deleted) continue
            if (trimmed(key, old)) out.remove(key) else out[key] = SyncRecord(updatedAt = old.updatedAt, deletedAt = now, by = deviceId)
        }
        return prune(out, now)
    }

    /**
     * 合并结果应用到本机以后，把影子对齐到合并结果：本机现在和合并结果一样的条目沿用合并结果的时间和设备，
     * 删掉的写合并结果里的墓碑。应用不了的（文件还没刮削到、超出历史上限）不进影子。
     */
    fun adopt(
        shadow: Map<String, SyncRecord>?,
        current: Map<String, LocalItem>,
        merged: Map<String, SyncRecord>,
    ): Map<String, SyncRecord> {
        val out = LinkedHashMap(shadow.orEmpty())
        for ((key, item) in current) {
            val m = merged[key]
            if (m.present && m!!.data == item.data) out[key] = m
        }
        for ((key, m) in merged) {
            if (key in current) continue
            if (m.deleted) out[key] = m
        }
        return out
    }

    // ------------------------------------------------------------------------------------ 第一次连接

    /**
     * 「用这台的覆盖云端」：上传本机的全部条目，云端有、本机没有的写墓碑，其他设备下次同步时也会变成这样。
     * 和云端内容不同的条目时间记成 [now]，保证在别的设备上也是新的一边。
     */
    fun overwriteRemote(local: SyncSections, remote: SyncSections, enabled: Set<SyncSection>, now: Long, deviceId: String): SyncSections {
        val out = LinkedHashMap<String, Map<String, SyncRecord>>()
        remote.forEach { (k, v) -> if (SyncSection.of(k)?.let { it !in enabled } != false) out[k] = v }
        for (s in enabled) {
            val l = local[s.key].orEmpty()
            val r = remote[s.key].orEmpty()
            val records = LinkedHashMap<String, SyncRecord>()
            for ((key, rec) in l) {
                if (!rec.present) continue
                records[key] = if (sameState(rec, r[key])) latest(rec, r[key])!! else SyncRecord(updatedAt = now, data = rec.data, by = deviceId)
            }
            for ((key, rec) in r) {
                if (key in records) continue
                records[key] = if (rec.deleted) rec else SyncRecord(updatedAt = rec.updatedAt, deletedAt = now, by = deviceId)
            }
            out[s.key] = prune(records, now)
        }
        return out
    }

    /** 「用云端的替换这台」：云端的分区原样当结果，本机多出来的条目会被删掉。 */
    fun useRemote(remote: SyncSections, enabled: Set<SyncSection>, now: Long): SyncSections =
        remote.mapValues { (k, v) -> if (SyncSection.of(k) in enabled) prune(v, now) else v }

    /** 分区是否完全一样（连同每条的时间和设备）：一样就不用上传。空分区和没有这个分区算一样。 */
    fun sameSections(a: SyncSections, b: SyncSections): Boolean {
        val keys = a.keys.filter { a[it].orEmpty().isNotEmpty() }.toSet() + b.keys.filter { b[it].orEmpty().isNotEmpty() }.toSet()
        return keys.all { k -> a[k].orEmpty() == b[k].orEmpty() }
    }
}
