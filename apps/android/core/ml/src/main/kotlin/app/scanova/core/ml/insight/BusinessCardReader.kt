package app.scanova.core.ml.insight

/** What stands on a business card. Everything can be missing. */
data class BusinessCard(
    val name: String? = null,
    val jobTitle: String? = null,
    val company: String? = null,
    val phones: List<CardPhone> = emptyList(),
    val emails: List<String> = emptyList(),
    val websites: List<String> = emptyList(),
    val address: String? = null,
) {
    val isEmpty: Boolean get() = this == BusinessCard()
}

data class CardPhone(val number: String, val kind: PhoneKind)

enum class PhoneKind { MOBILE, WORK, FAX }

/** A line on the card and how tall its letters are (any unit): the name is rarely printed small. */
data class CardLine(val text: String, val height: Float = 1f)

/**
 * Reads a business card: what looks like an e-mail address, a web address or a
 * phone number is one; the rest is told apart by its words (job titles,
 * company forms, streets), by the e-mail address, which often repeats the
 * name and the company, and by its size. Measured by `BusinessCardReaderTest`.
 */
object BusinessCardReader {
    fun read(lines: List<CardLine>): BusinessCard {
        val clean = lines.map { CardLine(it.text.replace(SPACES, " ").trim(), it.height) }.filter { it.text.isNotEmpty() }.flatMap(::nameAndJob)
        val emails = clean.flatMap { emails(it.text) }.distinct()
        val websites = clean.flatMap { websites(it.text) }.distinctBy { it.removePrefix("www.") }
        val phones = clean.flatMap { phones(it.text) }.distinctBy { it.number.filter(Char::isDigit) }
        // What is left are the lines with words.
        val words = clean.filter { line -> !isContactLine(line.text) }
        val address = address(clean)
        val rest = words.filter { it.text !in address }

        val jobTitle = rest.firstOrNull { isJobTitle(it.text) }
        val name = name(rest.filter { it !== jobTitle }, jobTitle, rest, emails)
        val company = company(rest.filter { it !== jobTitle && it !== name }, emails, websites)
        return BusinessCard(
            name = name?.text?.let(::personName),
            jobTitle = jobTitle?.text?.let(Headings::tidy),
            company = company?.text?.let(Headings::tidy),
            phones = phones,
            emails = emails,
            websites = websites,
            address = address.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.trim().trimEnd(',', '.', ';') },
        )
    }

    /** Whether a text of these [lines] is as short as a card and has the contact details of one. */
    internal fun looksLikeCard(lines: List<String>): Boolean {
        if (lines.size !in 3..MAX_LINES || lines.sumOf { it.length } > MAX_CHARS) return false
        val words = MatchText.of(lines.joinToString("\n"))
        if (NOT_ON_A_CARD.any(words::contains)) return false
        val hasPhone = lines.any { phones(it).isNotEmpty() }
        val hasEmail = lines.any { emails(it).isNotEmpty() }
        val hasWebsite = lines.any { websites(it).isNotEmpty() }
        val hasJobTitle = lines.any(::isJobTitle)
        return when {
            hasPhone && hasEmail -> hasWebsite || hasJobTitle
            hasPhone || hasEmail -> hasJobTitle && lines.any { isPersonName(it) }
            else -> false
        }
    }

    /** "Peter Novak, Owner" and "Jane Doe | Head of Sales" are two lines on most cards. */
    private fun nameAndJob(line: CardLine): List<CardLine> {
        val (name, job) = NAME_AND_JOB.find(line.text)?.destructured ?: return listOf(line)
        return if (isPersonName(name) && isJobTitle(job)) listOf(line.copy(text = name), line.copy(text = job)) else listOf(line)
    }

    private val NAME_AND_JOB = Regex("^(.+?)\\s*(?:,|\\||–|—| - |•|·)\\s*(.+)$")

    // ── What has a shape of its own ─────────────────────────────────────

    private val SPACES = Regex("[\\s\\u00A0\\u202F]+")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")

    /** The recogniser likes to put a space at the @ and after dots: "sara @acme. com". */
    private fun closeGaps(line: String): String =
        line.replace(Regex("\\s*@\\s*"), "@").replace(Regex("(?<=[\\w])\\s?\\.\\s?(?=(?:$ENDINGS)\\b)", RegexOption.IGNORE_CASE), ".")

    private fun emails(line: String): List<String> {
        if ('@' !in line) return emptyList()
        return EMAIL.findAll(closeGaps(line)).map { it.value.trimEnd('.').lowercase() }.toList()
    }

    private const val ENDINGS =
        "com|org|net|edu|gov|info|biz|io|co|ai|app|dev|me|tech|shop|online|store|studio|agency|design|law|health|pk|uk|us|de|fr|es|it|nl|at|ch|eu|in|ae|sa|qa|ca|au|nz|sg|my|za|tr|se|no|dk|fi|pl|pt|ie|be"

    /** After "www." any ending will do; without it only a well-known one tells an address from a word with a dot. */
    private val WEBSITE = Regex(
        "(?<![@\\w.-])(?:https?://)?(www\\.\\s?[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*\\.[a-z]{2,}|[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*\\.(?:$ENDINGS))(/[\\w./-]*)?(?![\\w@])",
        RegexOption.IGNORE_CASE,
    )

    private fun websites(line: String): List<String> = WEBSITE.findAll(closeGaps(line))
        .map { (it.groupValues[1].replace(" ", "") + it.groupValues[2]).lowercase().trimEnd('/', '.') }
        // "M.Sc" and "J.Smith" are not addresses: one needs www. or a name of some length.
        .filter { it.startsWith("www.") || it.substringBefore('.').length >= MIN_DOMAIN }
        .toList()

    private val PHONE = Regex("(?:\\+|\\(?00\\)?\\s?)?\\(?\\d[\\d\\s().\\-/–]{5,48}\\d")
    private val EXTENSION = Regex("^\\s*(?:ext|extension|x)\\.?\\s*:?\\s*(\\d{1,5})", RegexOption.IGNORE_CASE)
    private val MOBILE_LABEL = Regex("\\b(?:m|mob|mobile|cell|c|whatsapp|wa|handy)\\b\\.?", RegexOption.IGNORE_CASE)
    private val FAX_LABEL = Regex("\\b(?:f|fax|telefax)\\b\\.?", RegexOption.IGNORE_CASE)
    private val NUMBER_OF_SOMETHING_ELSE = Regex("\\b(?:ntn|strn|vat|reg|registration|license|licence|cnic|iban|account|a/c|tax)\\b", RegexOption.IGNORE_CASE)

    private fun phones(line: String): List<CardPhone> {
        val text = DateFinder.fixDigits(line)
        if (NUMBER_OF_SOMETHING_ELSE.containsMatchIn(text)) return emptyList()
        val found = ArrayList<CardPhone>()
        var from = 0
        for (match in PHONE.findAll(text)) {
            val label = text.substring(from, match.range.first)
            from = match.range.last + 1
            // "021 1234567 / 021 7654321" are two numbers.
            for (part in match.value.split(Regex("\\s+/\\s+|\\s+[–-]\\s+(?=[+0])"))) {
                val digits = part.count(Char::isDigit)
                if (digits !in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS) continue
                val kind = when {
                    FAX_LABEL.containsMatchIn(label) -> PhoneKind.FAX
                    MOBILE_LABEL.containsMatchIn(label) -> PhoneKind.MOBILE
                    else -> PhoneKind.WORK
                }
                // A comma makes the phone wait before it dials the extension.
                val extension = EXTENSION.find(text.substring(from))?.groupValues?.get(1)?.let { ",$it" }.orEmpty()
                found += CardPhone(part.replace(SPACES, " ").trim() + extension, kind)
            }
        }
        return found
    }

    private fun isContactLine(line: String): Boolean =
        '@' in line || websites(line).isNotEmpty() || phones(line).isNotEmpty() || line.count(Char::isLetter) < MIN_WORD

    // ── What is told by its words ───────────────────────────────────────

    private val JOBS = folded(
        "manager", "director", "engineer", "officer", "ceo", "cto", "cfo", "coo", "founder", "co founder", "president", "vice president",
        "consultant", "designer", "developer", "executive", "head of", "team lead", "lead", "chief", "partner", "accountant", "architect",
        "lawyer", "attorney", "advocate", "assistant", "coordinator", "representative", "analyst", "specialist", "owner", "proprietor",
        "professor", "lecturer", "supervisor", "administrator", "agent", "broker", "advisor", "adviser", "surgeon", "physician", "dentist",
        "teacher", "technician", "photographer", "chef", "realtor", "editor", "journalist", "researcher", "scientist", "secretary",
        "principal", "chairman", "chairperson", "chairwoman", "associate", "sales", "marketing", "therapist", "nurse", "pharmacist",
        "electrician", "plumber", "stylist", "trainer", "coach", "planner", "producer", "auditor", "programmer", "receptionist",
        "cardiologist", "dermatologist", "psychologist", "veterinarian", "interpreter", "translator", "notary", "buyer", "recruiter",
    )
    private val COMPANY_WORDS = folded(
        "ltd", "limited", "llc", "llp", "inc", "gmbh", "pvt", "corp", "corporation", "company", "co", "group", "solutions", "technologies",
        "technology", "systems", "services", "enterprises", "industries", "international", "associates", "bank", "hospital", "clinic",
        "university", "college", "school", "institute", "studio", "studios", "agency", "consulting", "consultants", "holdings", "traders",
        "trading", "foundation", "motors", "pharma", "textiles", "foods", "logistics", "media", "software", "labs", "partners", "builders",
        "developers", "properties", "real estate", "insurance", "travels", "hotel", "restaurant", "law firm", "chambers", "council",
        "ministry", "department", "store", "shop", "salon", "gallery", "works", "factory", "engineering", "construction",
    )
    private val ADDRESS_WORDS = folded(
        "street", "st", "road", "rd", "avenue", "ave", "lane", "floor", "suite", "block", "plot", "house no", "office no", "po box",
        "p o box", "sector", "phase", "building", "tower", "plaza", "drive", "boulevard", "blvd", "square", "highway", "area",
        "industrial estate", "town", "colony", "postcode", "zip", "near", "opposite", "strasse", "gasse", "platz", "address",
    )

    /** A CV or a letterhead starts like a card and goes on like this. */
    private val NOT_ON_A_CARD = folded(
        "education", "experience", "skills", "curriculum vitae", "resume", "references", "objective", "dear", "subject", "date",
        "invoice", "receipt", "order", "total", "date of birth", "patient", "rx",
    )

    private fun folded(vararg phrases: String): List<String> = phrases.map(MatchText::fold)

    private fun isJobTitle(line: String): Boolean {
        if (line.length > MAX_JOB || line.count(Char::isDigit) > 2 || '@' in line) return false
        val words = MatchText.of(line)
        // "Khan Law Associates (Pvt) Ltd" and "Partners Group" are companies.
        return JOBS.any(words::contains) && LEGAL_FORMS.none(words::contains) && ADDRESS_WORDS.none(words::contains)
    }

    private val LEGAL_FORMS = folded("ltd", "limited", "llc", "llp", "inc", "gmbh", "pvt", "corp", "corporation", "associates", "partners", "consultants")
    private val POSTAL_CODE = Regex("(?<![\\d+-])\\d{4,6}(?![\\d-])|\\b[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2}\\b")

    /** The lines of the postal address, which stand together: from the first that names a street to the last that is still a place. */
    private fun address(lines: List<CardLine>): List<String> {
        val isPlace = lines.map { (text) ->
            val shaped = '@' in text || websites(text).isNotEmpty() || phones(text).isNotEmpty()
            val words = MatchText.of(text)
            !shaped && !isJobTitle(text) && (
                (ADDRESS_WORDS.any(words::contains) && (text.any(Char::isDigit) || ',' in text || text.split(' ').size > 2)) ||
                    (POSTAL_CODE.containsMatchIn(text) && text.count(Char::isLetter) >= MIN_WORD)
                )
        }
        val first = isPlace.indexOf(true)
        if (first < 0) return emptyList()
        var last = first
        while (last + 1 < lines.size && (isPlace[last + 1] || isPlaceName(lines[last + 1].text))) last++
        return lines.subList(first, last + 1).map { it.text }
    }

    /** "Karachi, Pakistan" after a street. */
    private fun isPlaceName(line: String): Boolean {
        val words = MatchText.of(line)
        return ',' in line && !isContactLine(line) && !isJobTitle(line) && COMPANY_WORDS.none(words::contains) && line.split(' ').size <= 4
    }

    // ── Name and company ────────────────────────────────────────────────

    private val HONORIFIC = Regex("^(?:mr|mrs|ms|miss|dr|prof|engr|eng|ing|adv|barrister|sir|syed)\\.?\\s+", RegexOption.IGNORE_CASE)
    private val DEGREES = Regex("(?:,|\\s\\(|\\s+(?=(?:MBBS|FCPS|MD|PhD|Ph\\.D|MBA|BSc|MSc|B\\.Sc|M\\.Sc|FCA|ACCA|CPA|LLB|LL\\.B|BDS|PE|Esq)\\b)).*$", RegexOption.IGNORE_CASE)
    private val NAME = Regex("^\\p{Lu}[\\p{L}.'’-]*(?: (?:\\p{Lu}[\\p{L}.'’-]*|bin|ibn|ul|ur|de|da|del|van|von|der|al|el|la|le)){1,4}$")

    private fun isPersonName(line: String): Boolean {
        val bare = line.replace(DEGREES, "").trim()
        if (!NAME.matches(bare) || bare.length > MAX_NAME) return false
        val words = MatchText.of(bare)
        return !isJobTitle(bare) && COMPANY_WORDS.none(words::contains) && ADDRESS_WORDS.none(words::contains) && Headings.readsAsWords(bare)
    }

    private fun personName(line: String): String {
        val name = line.replace(DEGREES, "").trim()
        return if (name.any(Char::isUpperCase)) Headings.tidy(name) else capitalized(name)
    }

    private fun capitalized(line: String): String = line.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

    private fun name(candidates: List<CardLine>, jobTitle: CardLine?, all: List<CardLine>, emails: List<String>): CardLine? {
        val tallest = candidates.maxOfOrNull { it.height } ?: return null
        val jobAt = all.indexOf(jobTitle)
        // "sara.malik@…", "smalik@…": the address often is the name.
        val mailNames = emails.map { it.substringBefore('@') }
        fun parts(line: String) = line.replace(DEGREES, "").replace(HONORIFIC, "").lowercase().split(' ')
            .map { part -> part.filter(Char::isLetter) }.filter { it.length >= MIN_WORD }

        fun inMail(line: String) = parts(line).count { part -> mailNames.any { part in it } }
        // Some cards are set in small letters throughout; then the e-mail address must say that it is a name.
        val names = candidates.filter { isPersonName(it.text) || (inMail(it.text) > 0 && isPersonName(capitalized(it.text))) }
        return names.maxByOrNull { line ->
            val parts = parts(line.text)
            val inMail = inMail(line.text)
            val at = all.indexOf(line)
            var score = inMail * 4.0
            if (HONORIFIC.containsMatchIn(line.text)) score += 3
            if (jobTitle != null && jobAt - at == 1) score += 3 else if (jobTitle != null && at - jobAt == 1) score += 1
            score += 2.0 * line.height / tallest
            // Two or three words, as names mostly have.
            if (parts.size in 2..3) score += 0.5
            score
        }
    }

    private val COMMON_MAIL = setOf("gmail", "yahoo", "hotmail", "outlook", "icloud", "live", "aol", "proton", "protonmail", "gmx", "web", "mail", "msn", "ymail")

    private fun company(candidates: List<CardLine>, emails: List<String>, websites: List<String>): CardLine? {
        val domains = (emails.map { it.substringAfter('@') } + websites.map { it.removePrefix("www.").substringBefore('/') })
            .map { it.substringBefore('.') }.filter { it.length >= MIN_DOMAIN && it !in COMMON_MAIL }.toSet()
        val tallest = candidates.maxOfOrNull { it.height } ?: return null
        return candidates.filter { Headings.looksLikeTitle(it.text) && it.text.length <= MAX_COMPANY }.map { line ->
            val letters = line.text.lowercase().filter(Char::isLetterOrDigit)
            val words = MatchText.of(line.text)
            var score = 0.0
            if (domains.any { domain -> domain.filter(Char::isLetterOrDigit).let { it in letters || (letters.length >= MIN_DOMAIN && letters in it) } }) score += 5
            if (COMPANY_WORDS.any(words::contains)) score += 3
            // A logo is printed large; a slogan is not.
            if (line.height >= tallest * TALL) score += 1
            line to score
        }.filter { it.second >= MIN_COMPANY_SCORE }.maxByOrNull { it.second }?.first
    }

    private const val MAX_LINES = 16
    private const val MAX_CHARS = 420
    private const val MAX_JOB = 60
    private const val MAX_NAME = 40
    private const val MAX_COMPANY = 60
    private const val MIN_WORD = 3
    private const val MIN_DOMAIN = 3
    private const val MIN_PHONE_DIGITS = 7
    private const val MAX_PHONE_DIGITS = 15
    private const val TALL = 0.9f
    private const val MIN_COMPANY_SCORE = 3.0
}
