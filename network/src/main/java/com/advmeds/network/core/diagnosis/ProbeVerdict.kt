package com.advmeds.network.core.diagnosis

/**
 * 主動探測用的結論輔助。不修改 mWall 的 [DiagnosisJudge]，只在外面補兩條規則。
 */
object ProbeVerdict {

    /**
     * 同一類探測打了多個網址時，取最能代表「連得到」的一個：
     * 成功 > 有回應但是 HTTP 錯誤 > 其他（取第一個）。沒有結果時回傳 null。
     */
    fun bestOf(results: List<ProbeResult>): ProbeResult? =
        results.firstOrNull { it.isOk }
            ?: results.firstOrNull { it.isReachable }
            ?: results.firstOrNull()

    /**
     * 主動探測的結論。
     *
     * [DiagnosisJudge] 是給「頁面已經出錯」時用的，什麼都沒發現時會落到 PAGE_NOT_RENDERED。
     * 主動探測沒有頁面錯誤可看，落到這裡代表未發現問題，回傳 null。
     */
    fun judge(input: DiagnosisInput): Verdict? {
        val verdict = DiagnosisJudge.judge(input)
        if (verdict == Verdict.PAGE_NOT_RENDERED && input.pageFailure == null) return null
        return verdict
    }
}
