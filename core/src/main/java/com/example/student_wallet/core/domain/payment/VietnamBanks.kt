package com.example.student_wallet.core.domain.payment

/** A NAPAS member bank, identified inside VietQR codes by its six-digit BIN. */
data class VietnamBank(
    val bin: String,
    val shortName: String,
)

object VietnamBanks {

    val all: List<VietnamBank> = listOf(
        VietnamBank("970436", "Vietcombank"),
        VietnamBank("970415", "VietinBank"),
        VietnamBank("970418", "BIDV"),
        VietnamBank("970405", "Agribank"),
        VietnamBank("970422", "MB Bank"),
        VietnamBank("970407", "Techcombank"),
        VietnamBank("970416", "ACB"),
        VietnamBank("970432", "VPBank"),
        VietnamBank("970423", "TPBank"),
        VietnamBank("970403", "Sacombank"),
        VietnamBank("970437", "HDBank"),
        VietnamBank("970441", "VIB"),
        VietnamBank("970443", "SHB"),
        VietnamBank("970448", "OCB"),
        VietnamBank("970426", "MSB"),
        VietnamBank("970431", "Eximbank"),
        VietnamBank("970440", "SeABank"),
        VietnamBank("970449", "LPBank"),
        VietnamBank("970454", "BVBank"),
        VietnamBank("970429", "SCB"),
        VietnamBank("970425", "ABBANK"),
        VietnamBank("970428", "Nam A Bank"),
        VietnamBank("970409", "Bac A Bank"),
        VietnamBank("970412", "PVcomBank"),
        VietnamBank("970427", "VietABank"),
        VietnamBank("970452", "KienlongBank"),
        VietnamBank("970438", "BaoViet Bank"),
        VietnamBank("970400", "SaigonBank"),
        VietnamBank("970419", "NCB"),
        VietnamBank("970424", "Shinhan Bank"),
        VietnamBank("970457", "Woori Bank"),
        VietnamBank("970458", "UOB"),
        VietnamBank("546034", "CAKE by VPBank"),
        VietnamBank("546035", "Ubank by VPBank"),
        VietnamBank("963388", "Timo"),
        VietnamBank("971005", "Viettel Money"),
        VietnamBank("971011", "VNPT Money"),
    )

    /** Wallets that receive bank transfers under their own code. They are named, but not offered as a bank of the user. */
    private val wallets = listOf(VietnamBank("971025", "MoMo"), VietnamBank("971101", "ZaloPay"))

    private val byBin: Map<String, VietnamBank> = (all + wallets).associateBy { it.bin }

    fun findByBin(bin: String): VietnamBank? = byBin[bin]
}
