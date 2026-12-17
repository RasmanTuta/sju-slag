// Verktøyene nissene i forberedelsesverkstedet har. Et verktøy er en
// definisjon (det modellen ser) og en kjør-funksjon (det som faktisk skjer).
// kjør = null betyr stub, og da sendes verktøyet ikke til modellen.
package nisseverksted

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

val DATA = Miljo.ROT.resolve("data")
val REFERATER = DATA.resolve("referater")

private val FRONTMATTER = Regex("""^---\n(.*?)\n---\n(.*)$""", RegexOption.DOT_MATCHES_ALL)

// Et referat er markdown med frontmatter øverst: nøkkel: verdi mellom to ---.
fun lesReferat(fil: Path): Map<String, Any?> {
    val rå = Files.readString(fil).replace("\r\n", "\n")
    val m = FRONTMATTER.matchEntire(rå) ?: throw IllegalStateException("${fil.name} mangler frontmatter.")
    val felt = m.groupValues[1].split("\n")
        .filter { it.indexOf(':') > 0 }
        .associate { it.substringBefore(":").trim() to it.substringAfter(":").trim() }
    return mapOf(
        "id" to felt["id"],
        "dato" to felt["dato"],
        "kunde" to felt["kunde"],
        "type" to felt["type"],
        "tittel" to felt["tittel"],
        "deltakere" to (felt["deltakere"] ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() },
        "tekst" to m.groupValues[2].trim(),
    )
}

// Alle referatene, eldste først.
fun alleReferater(): List<Map<String, Any?>> =
    REFERATER.listDirectoryEntries("*.md")
        .map(::lesReferat)
        .sortedWith(compareBy({ it["dato"] as String }, { it["id"] as String }))

// Godtar hele kundenavnet eller en del av det (Fjellbekk). Uten kunde: alle referatene.
fun forKunde(alle: List<Map<String, Any?>>, kunde: String?): List<Map<String, Any?>> {
    val s = (kunde ?: "").trim().lowercase()
    if (s.isEmpty()) return alle
    return alle.filter { (it["kunde"] as String).lowercase().contains(s) }.ifEmpty {
        val kunder = alle.map { it["kunde"] }.distinct().joinToString(", ")
        throw IllegalArgumentException("Fant ingen referater for kunden «$kunde». Kundene i referatene er: $kunder")
    }
}

val lesReferater = Verktoy(
    navn = "les_referater",
    beskrivelse = "Leser møtereferatene, fra kundemøter og interne møter, for alle kundene våre. " +
        "Uten referat: en liste med id, dato, kunde, type, tittel og deltakere, eldste først. " +
        "Med referat (id eller dato): hele referatet med teksten. Med kunde: bare referatene for den kunden.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "referat": { "type": "string", "description": "Id (R03) eller dato (2026-05-07)." },
        "kunde": { "type": "string", "description": "Kundens navn eller en del av det, f.eks. «Glitreheim». Utelat for alle kundene." }
      }
    }""",
) { inn ->
    val alle = forKunde(alleReferater(), inn.tekst("kunde"))
    val referat = inn.tekst("referat")
    if (referat.isNullOrEmpty()) return@Verktoy alle.map { it - "tekst" }
    val s = referat.trim().lowercase()
    alle.find { (it["id"] as String).lowercase() == s || it["dato"] == s }
        ?: throw IllegalArgumentException("Fant ikke referatet «$referat». Referatene er: ${alle.joinToString(", ") { "${it["id"]} (${it["dato"]})" }}")
}

val sokIReferater = Verktoy(
    navn = "sok_i_referater",
    beskrivelse = "Søker etter ord i alle møtereferatene. Gir avsnittene der alle ordene finnes, med id, dato, kunde og type på referatet. " +
        "Med kunde: bare den kundens referater. Søket ser ikke sammenhengen rundt, så les referatet med les_referater når du har funnet det.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "sok": { "type": "string", "description": "Ett eller flere ord, f.eks. «budsjett» eller «go-live dato»." },
        "kunde": { "type": "string", "description": "Kundens navn eller en del av det, f.eks. «Glitreheim». Utelat for alle kundene." }
      },
      "required": ["sok"]
    }""",
) { inn ->
    val sok = inn.tekst("sok") ?: ""
    val ordene = sok.trim().lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (ordene.isEmpty()) throw IllegalArgumentException("Si hva du vil søke etter, f.eks. «budsjett».")
    val resultat = forKunde(alleReferater(), inn.tekst("kunde")).mapNotNull { r ->
        val avsnitt = (r["tekst"] as String).split("\n")
            .map { it.trim() }
            .filter { l -> l.isNotEmpty() && ordene.all { l.lowercase().contains(it) } }
        if (avsnitt.isEmpty()) null
        else mapOf("id" to r["id"], "dato" to r["dato"], "kunde" to r["kunde"], "type" to r["type"], "tittel" to r["tittel"], "treff" to avsnitt)
    }
    resultat.ifEmpty { "Ingen treff på «$sok» i referatene. Prøv et annet ord, eller les_referater for å se alle." }
}

val hentSaker = Verktoy(
    navn = "hent_saker",
    beskrivelse = "Henter saker fra saksverktøyet, med status, datoer, ansvarlig og kommentarer. " +
        "Filtrer på kunde og status. Status er en av: åpen, i arbeid, venter på kunde, løst, avvist.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "kunde": { "type": "string", "description": "Kundens navn eller en entydig del av det, f.eks. «Glitreheim Fjernvarme AS». Utelat for alle kundene." },
        "status": { "type": "string", "description": "En av: åpen, i arbeid, venter på kunde, løst, avvist." }
      }
    }""",
) { inn ->
    val alle: List<Map<String, Any?>> = Json.les(DATA.resolve("saker.json"))
    val kunde = velgKunde(alle.map { it["kunde"] as String }, inn.tekst("kunde"))
    val status = inn.tekst("status")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    if (status != null && status !in SAKSSTATUSER) {
        throw IllegalArgumentException("Ukjent status «$status». Gyldige verdier: ${SAKSSTATUSER.joinToString(", ")}")
    }
    val saker = alle.filter { (kunde == null || it["kunde"] == kunde) && (status == null || it["status"] == status) }
    saker.ifEmpty { "Ingen saker for ${kunde ?: "noen kunde"}${status?.let { " med status «$it»" } ?: ""}." }
}

val SAKSSTATUSER = listOf("åpen", "i arbeid", "venter på kunde", "løst", "avvist")

// Finner ett kundenavn fra hele navnet eller en del av det. Treffer delen flere
// kunder (Glitre: Glitreheim og Glitrevik), er det en feil, ikke en blanding.
fun velgKunde(kunder: List<String>, kunde: String?): String? {
    val s = (kunde ?: "").trim().lowercase()
    if (s.isEmpty()) return null
    val navn = kunder.distinct()
    navn.find { it.lowercase() == s }?.let { return it }
    val treff = navn.filter { it.lowercase().contains(s) }
    return when (treff.size) {
        1 -> treff.single()
        0 -> throw IllegalArgumentException("Fant ingen kunde «$kunde». Kundene er: ${navn.joinToString(", ")}")
        else -> throw IllegalArgumentException("«$kunde» passer flere kunder: ${treff.joinToString(", ")}. Bruk hele navnet.")
    }
}

val lesLeveranseplan = Verktoy(
    navn = "les_leveranseplan",
    beskrivelse = "Leser leveranseplanene: milepælene med planlagt dato, status og hva som inngår. Det finnes én plan per kunde. " +
        "Uten kunde: alle planene. Med kunde: bare den kundens plan. Milepælene er nummerert per plan (M1, M2 ...), " +
        "så send med kunde når du spør etter en milepæl.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "kunde": { "type": "string", "description": "Kundens navn eller en del av det, f.eks. «Glitreheim». Utelat for alle planene." },
        "milepael": { "type": "string", "description": "Id på milepælen, f.eks. M2." }
      }
    }""",
) { inn ->
    val alle: List<Map<String, Any?>> = Json.les(DATA.resolve("leveranseplan.json"))
    val kunde = velgKunde(alle.map { it["kunde"] as String }, inn.tekst("kunde"))
    val planer = if (kunde == null) alle else alle.filter { it["kunde"] == kunde }
    val milepael = inn.tekst("milepael")?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        ?: return@Verktoy if (kunde == null) planer else planer.single()

    @Suppress("UNCHECKED_CAST")
    fun milepæler(plan: Map<String, Any?>) = plan["milepæler"] as List<Map<String, Any?>>
    val treff = planer.flatMap { plan ->
        milepæler(plan).filter { (it["id"] as String).uppercase() == milepael }
            .map { mapOf("kunde" to plan["kunde"], "prosjekt" to plan["prosjekt"]) + it }
    }
    when {
        treff.size == 1 -> treff.single()
        treff.size > 1 -> throw IllegalArgumentException(
            "$milepael finnes i flere planer (${treff.joinToString(", ") { it["kunde"] as String }}). Send med kunde.")
        else -> throw IllegalArgumentException(
            "Fant ikke milepælen «$milepael». Milepælene er: " +
                planer.joinToString("; ") { p -> "${p["kunde"]}: ${milepæler(p).joinToString(", ") { it["id"] as String }}" })
    }
}

// Advokatnissens verktøy: slår opp én kilde ordrett, så påstandene på siden kan
// sjekkes mot det som faktisk står der. Referat- og sak-id-er er unike på tvers
// av kundene. Milepæler (M1 ...) er nummerert per plan og trenger kunde.
val slaOppKilde = Verktoy(
    navn = "sla_opp_kilde",
    beskrivelse = "Slår opp én kilde ordrett ut fra id-en: et referat (R03), en sak (S-107, FB-4, KV-12) " +
        "eller en milepæl i leveranseplanen (M4, krever kunde). Referatet viser om det var et kundemøte eller internt, " +
        "og saken om den er synlig for kunden.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "id": { "type": "string", "description": "Id på kilden, f.eks. R03, S-107 eller M4." },
        "kunde": { "type": "string", "description": "Kundens navn. Må med for milepæler." }
      },
      "required": ["id"]
    }""",
) { inn ->
    val id = inn.tekst("id")?.trim()?.uppercase().orEmpty()
    when {
        id.isEmpty() -> throw IllegalArgumentException("Si hvilken id du vil slå opp, f.eks. R03, S-107 eller M4.")
        Regex("""R\d+""").matches(id) -> alleReferater().find { (it["id"] as String).uppercase() == id }
            ?: throw IllegalArgumentException("Fant ikke referatet $id. Referatene er ${alleReferater().map { it["id"] as String }.sorted().joinToString(", ")}.")
        Regex("""M\d+""").matches(id) -> {
            if (inn.tekst("kunde").isNullOrBlank()) throw IllegalArgumentException("Milepæler er nummerert per plan. Send med kunde.")
            lesLeveranseplan.kjør!!(Inndata(mapOf("kunde" to inn.tekst("kunde"), "milepael" to id)))
        }
        else -> Json.les<List<Map<String, Any?>>>(DATA.resolve("saker.json")).find { (it["id"] as String).uppercase() == id }
            ?: throw IllegalArgumentException("Fant ingen kilde med id «$id». Referater er R01, R02 ..., saker S-101, FB-1, KV-1 ..., milepæler M1, M2 ...")
    }
}
