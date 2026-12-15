package app.audiobooks

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

const val UPDATE_REPO = "Lykas225/Shelest"

// Forest Gold default + optional user accents
val ACCENTS = listOf(
    0xFFE6AD4FL, // Лесное золото (default)
    0xFF5FB887L, // Изумрудный лист
    0xFFE87A54L, // Тёплый янтарь
    0xFF4EC5C1L, // Бирюзовый ручей
    0xFFA988F5L  // Сумеречный фиолет
)

val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@Immutable
data class GenreCategory(
    val name: String,
    val slugs: List<String>,
    val subgenres: List<String>,
    val keywords: List<String>
)

val GENRE_CATEGORIES = listOf(
    GenreCategory(
        name = "Фантастика",
        slugs = listOf("fantastika", "fiction", "sci-fi", "fantastika-fentezi"),
        subgenres = listOf(
            "Попаданцы", "Космоопера", "Боевая фантастика", "Постапокалипсис",
            "Киберпанк", "Научная фантастика", "ЛитРПГ", "РеалРПГ",
            "Альтернативная история", "Путешествия во времени", "Стимпанк"
        ),
        keywords = listOf("фантаст", "космос", "звезд", "галактик", "попадан", "апокалип", "сталкер", "кибер", "литрпг", "планет")
    ),
    GenreCategory(
        name = "Фэнтези",
        slugs = listOf("fentezi", "fantasy", "fantastika-fentezi"),
        subgenres = listOf(
            "Боевое фэнтези", "Городское фэнтези", "Тёмное фэнтези", "Бытовое фэнтези",
            "Славянское фэнтези", "Эпическое фэнтези", "Юмористическое фэнтези",
            "Любовное фэнтези", "Академия магии", "Бояръ-аниме", "Магический детектив"
        ),
        keywords = listOf("фэнтез", "маг", "дракон", "эльф", "ведьм", "чародей", "меч", "корол", "некромант", "бояр")
    ),
    GenreCategory(
        name = "Детективы",
        slugs = listOf("detektivy", "detektiv", "detective", "detektivy-trillery"),
        subgenres = listOf(
            "Классический детектив", "Полицейский детектив", "Исторический детектив",
            "Иронический детектив", "Нуар", "Криминал", "Шпионский детектив",
            "Закрытая комната", "Частный сыск", "Расследование"
        ),
        keywords = listOf("детектив", "сыск", "убийств", "расследован", "полиц", "следователь", "криминал", "тайна", "шпион")
    ),
    GenreCategory(
        name = "Триллеры",
        slugs = listOf("trillery", "triller", "thriller", "detektivy-trillery"),
        subgenres = listOf(
            "Психологический триллер", "Маньяки", "Мистический триллер",
            "Технотриллер", "Медицинский триллер", "Выживание", "Заговоры", "Остросюжетный"
        ),
        keywords = listOf("триллер", "маньяк", "напряж", "заговор", "выживан", "погоня", "ловушка", "опасн")
    ),
    GenreCategory(
        name = "Ужасы и мистика",
        slugs = listOf("uzhasy", "uzhasy-mistika", "mistika", "horror"),
        subgenres = listOf(
            "Мистика", "Хоррор", "Лавкрафт", "Зомби", "Сверхъестественное",
            "Готика", "Призраки", "Страшные рассказы", "Паранормальное"
        ),
        keywords = listOf("ужас", "мистик", "хоррор", "кошмар", "призрак", "зомби", "проклят", "лавкрафт", "мрак")
    ),
    GenreCategory(
        name = "Приключения",
        slugs = listOf("priklyucheniya", "priklucheniya", "adventure"),
        subgenres = listOf(
            "Морские приключения", "Пираты", "Вестерн", "Исторические приключения",
            "Выживание", "Путешествия", "Охота и тайга", "Поиск сокровищ"
        ),
        keywords = listOf("приключен", "пират", "экспедиц", "путешеств", "сокровищ", "вестерн", "остров", "тайга")
    ),
    GenreCategory(
        name = "Историческая литература",
        slugs = listOf("istoriya", "istoricheskie", "istoricheskaya-literatura", "history"),
        subgenres = listOf(
            "История России", "Древний мир", "Средневековье", "Вторая мировая",
            "Военная проза", "Исторический роман", "Античность", "Эпоха викингов"
        ),
        keywords = listOf("истор", "война", "импер", "князь", "царь", "рыцар", "рим", "средневек", "полководец")
    ),
    GenreCategory(
        name = "Романтика и проза",
        slugs = listOf("roman", "lyubovnyj-roman", "romany", "proza", "sovremennaya-proza"),
        subgenres = listOf(
            "Современный любовный роман", "Исторический любовный роман", "Драма",
            "Семейная сага", "Современная проза", "Остросюжетный роман", "Психологическая проза"
        ),
        keywords = listOf("роман", "любов", "драма", "судьба", "семья", "чувств", "проза", "сердц")
    ),
    GenreCategory(
        name = "Классика",
        slugs = listOf("klassika", "classic", "russkaya-klassika"),
        subgenres = listOf(
            "Русская классика", "Зарубежная классика", "Антиутопия",
            "Советская проза", "Философская проза", "Поэзия", "Рассказы классиков"
        ),
        keywords = listOf("классик", "антиутоп", "достоевск", "толстой", "чехов", "булгаков", "ремарк", "оруэлл")
    ),
    GenreCategory(
        name = "Психология",
        slugs = listOf("psihologiya", "psikhologiya", "psychology", "samorazvitie"),
        subgenres = listOf(
            "Саморазвитие", "Психология отношений", "Продуктивность", "Мотивация",
            "Когнитивная психология", "Философия", "Нейронаука", "Привычки и фокус"
        ),
        keywords = listOf("психолог", "саморазвит", "мышлен", "привычк", "мозг", "эмоц", "философ", "мотивац")
    ),
    GenreCategory(
        name = "Бизнес",
        slugs = listOf("biznes", "business", "ekonomika"),
        subgenres = listOf(
            "Менеджмент", "Инвестиции", "Предпринимательство", "Переговоры",
            "Маркетинг", "Личные финансы", "Лидерство", "Экономика"
        ),
        keywords = listOf("бизнес", "финанс", "инвестиц", "управлен", "менеджмент", "маркетинг", "деньг", "переговор")
    ),
    GenreCategory(
        name = "Биографии",
        slugs = listOf("biografii", "memuary", "biography", "biografii-memuary"),
        subgenres = listOf(
            "Исторические личности", "Учёные и изобретатели", "Бизнесмены",
            "Военные мемуары", "Искусство и кино", "Путешественники", "ЖЗЛ"
        ),
        keywords = listOf("биограф", "мемуар", "воспоминан", "жизн", "дневник", "жзл")
    ),
    GenreCategory(
        name = "Юмор",
        slugs = listOf("yumor", "humor", "satira"),
        subgenres = listOf(
            "Юмористическая проза", "Сатира", "Юмористическое фэнтези",
            "Иронический детектив", "Юмористические рассказы", "Комедия"
        ),
        keywords = listOf("юмор", "сатир", "смешн", "ирони", "комед", "весел", "анекдот")
    ),
    GenreCategory(
        name = "Детские книги",
        slugs = listOf("detskie", "skazki", "children", "dlya-detej"),
        subgenres = listOf(
            "Сказки", "Аудиосказки", "Приключения для детей",
            "Подростковое фэнтези", "Школьная программа", "Познавательные"
        ),
        keywords = listOf("сказк", "детск", "подростк", "школьн", "малыш", "волшебн")
    ),
    GenreCategory(
        name = "Научпоп и образование",
        slugs = listOf("nauchno-populyarnaya", "nauchpop", "obrazovanie", "science"),
        subgenres = listOf(
            "Астрономия и космос", "Биология и эволюция", "История цивилизаций",
            "Физика", "Технологии и ИИ", "Медицина", "Иностранные языки"
        ),
        keywords = listOf("наук", "научпоп", "эволюц", "космос", "физик", "биолог", "медицин", "технолог")
    ),
    GenreCategory(
        name = "Аудиоспектакли",
        slugs = listOf("audiospektakl", "radiospektakl", "spektakli", "teatr"),
        subgenres = listOf(
            "Радиоспектакль", "Детективный спектакль", "Фантастический спектакль",
            "Классический театр", "Многоголосая озвучка", "С музыкальным оформлением"
        ),
        keywords = listOf("спектакл", "радиоспектакл", "театр", "ролям", "многоголос", "постановк")
    )
)

val GENRES: List<String> = GENRE_CATEGORIES.map { it.name }

val SMART_TAGS = listOf(
    "Попаданцы",
    "Боевое фэнтези",
    "Постапокалипсис",
    "ЛитРПГ",
    "Киберпанк",
    "Аудиоспектакль",
    "Космоопера",
    "Бояръ-аниме",
    "Классический детектив",
    "Тёмное фэнтези"
)

@Immutable
data class ShelestSkin(
    val isDark: Boolean,
    val accent: Color,
    val accentButton: Color,
    val accentLight: Color,
    val accentDark: Color,
    val bgTop: Color,
    val bgBottom: Color,
    val cardBg: Color,
    val cardBgAlt: Color,
    val cardBorder: Color,
    val searchBg: Color,
    val navBg: Color,
    val navBorder: Color,
    val subtleText: Color,
    val divider: Color,
    val forestGlow: Color
) {
    val bgGradient: Brush
        get() = Brush.verticalGradient(listOf(bgTop, bgBottom))

    val accentGradient: Brush
        get() = Brush.horizontalGradient(listOf(accentLight, accentButton, accentDark))

    val accentVerticalGradient: Brush
        get() = Brush.verticalGradient(listOf(accentLight, accentButton, accentDark))

    val catalogBentoGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(listOf(Color(0xFFC98B38), Color(0xFF7B5724), Color(0xFF23382B)))
        } else {
            // Sunlit forest gold blending into deep emerald pine — light mirror of dark forest Bento
            Brush.linearGradient(listOf(Color(0xFFD99D3E), Color(0xFF9B7230), Color(0xFF2D5B44)))
        }

    val libraryBentoGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(listOf(Color(0xFF244333), Color(0xFF1A3125), Color(0xFF2E3826)))
        } else {
            // Morning emerald-sage mist with a hint of sunlit birch warmth
            Brush.linearGradient(listOf(Color(0xFFC4DFCE), Color(0xFFD8ECE0), Color(0xFFEBE5CE)))
        }

    val darkBentoGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(listOf(Color(0xFF172820), Color(0xFF101D17)))
        } else {
            // Frosted sunlit pine-glass card surface
            Brush.linearGradient(listOf(Color(0xFFEEF7F1), Color(0xFFDFEDE4)))
        }

    val nowPlayingGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(listOf(Color(0xFF1D3228), Color(0xFF15251E), Color(0xFF232B1F)))
        } else {
            // Sunlit forest glass with soft golden honey sheen
            Brush.linearGradient(listOf(Color(0xFFDFEFE5), Color(0xFFEEF7F1), Color(0xFFF2EBDA)))
        }
}

val LocalShelestSkin = staticCompositionLocalOf {
    buildSkin(dark = true, accentHex = ACCENTS[0])
}

private fun blendColor(base: Color, target: Color, ratio: Float): Color {
    val inv = 1f - ratio
    return Color(
        red = (base.red * inv + target.red * ratio).coerceIn(0f, 1f),
        green = (base.green * inv + target.green * ratio).coerceIn(0f, 1f),
        blue = (base.blue * inv + target.blue * ratio).coerceIn(0f, 1f),
        alpha = 1f
    )
}

private fun lightForestAccent(accentHex: Long): Color = when (accentHex) {
    0xFFE6AD4FL -> Color(0xFFA66D12L) // Насыщенное лесное золото (контраст на светлом стекле)
    0xFF5FB887L -> Color(0xFF1E784BL) // Глубокий изумрудный лист
    0xFFE87A54L -> Color(0xFFB54924L) // Тёплый лесной янтарь
    0xFF4EC5C1L -> Color(0xFF147876L) // Глубокий бирюзовый ручей
    0xFFA988F5L -> Color(0xFF6648BFL) // Насыщенный сумеречный фиолет
    else -> blendColor(Color(accentHex), Color(0xFF182A1F), 0.36f)
}

fun buildSkin(dark: Boolean, accentHex: Long): ShelestSkin {
    val rawAccent = Color(accentHex)
    val lightAccent = blendColor(rawAccent, Color(0xFFFFE5A6), 0.35f)
    val darkAccent = blendColor(rawAccent, Color(0xFF7C4A0C), if (dark) 0.30f else 0.18f)
    return if (dark) {
        ShelestSkin(
            isDark = true,
            accent = rawAccent,
            accentButton = rawAccent,
            accentLight = lightAccent,
            accentDark = darkAccent,
            bgTop = Color(0xFF0E1B15),
            bgBottom = Color(0xFF070E0B),
            cardBg = Color(0xFF14231C),
            cardBgAlt = Color(0xFF1B2F26),
            cardBorder = Color(0xFF294336),
            searchBg = Color(0xFF12211A),
            navBg = Color(0xFF101E17),
            navBorder = Color(0xFF2A4538),
            subtleText = Color(0xFF93A79C),
            divider = Color(0xFF20352B),
            forestGlow = Color(0xFF2D5942)
        )
    } else {
        ShelestSkin(
            isDark = false,
            accent = lightForestAccent(accentHex),
            accentButton = rawAccent,
            accentLight = lightAccent,
            accentDark = darkAccent,
            bgTop = Color(0xFFDAEADF),
            bgBottom = Color(0xFFC5DCCD),
            cardBg = Color(0xFFEBF5EE),
            cardBgAlt = Color(0xFFDCECE1),
            cardBorder = Color(0xFFA7C6B3),
            searchBg = Color(0xFFF1F8F3),
            navBg = Color(0xFFE6F2EA),
            navBorder = Color(0xFFA2C2AE),
            subtleText = Color(0xFF3E5E4D),
            divider = Color(0xFFBAD3C3),
            forestGlow = Color(0xFF3F8460)
        )
    }
}

fun scheme(dark: Boolean, accentHex: Long): ColorScheme {
    val accent = if (dark) Color(accentHex) else lightForestAccent(accentHex)
    return if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF141008),
            secondary = Color(0xFF5FA87E),
            onSecondary = Color(0xFF0A140F),
            background = Color(0xFF0A140F),
            onBackground = Color(0xFFF2F6F3),
            surface = Color(0xFF13221B),
            onSurface = Color(0xFFF2F6F3),
            surfaceVariant = Color(0xFF1B2E25),
            onSurfaceVariant = Color(0xFF93A79C),
            outline = Color(0xFF2A4538),
            error = Color(0xFFFF7272)
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color(0xFFFFFFFF),
            secondary = Color(0xFF246947),
            onSecondary = Color.White,
            background = Color(0xFFD2E5D8),
            onBackground = Color(0xFF10241A),
            surface = Color(0xFFEBF5EE),
            onSurface = Color(0xFF10241A),
            surfaceVariant = Color(0xFFDCECE1),
            onSurfaceVariant = Color(0xFF3E5E4D),
            outline = Color(0xFFA7C6B3),
            error = Color(0xFFC43232)
        )
    }
}
