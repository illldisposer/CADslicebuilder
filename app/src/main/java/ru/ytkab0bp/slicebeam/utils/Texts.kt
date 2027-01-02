package ru.ytkab0bp.slicebeam.utils

/**
 * Translates messages that are written in German in the code. German is the source text, so a missing
 * entry simply stays German. {0}, {1} … are replaced by [args].
 */
internal fun tr(german: String, vararg args: Any?): String {
    val index = AppLanguage.current.index
    var text = if (index < 0) german else Texts.table[german]?.get(index) ?: german
    args.forEachIndexed { i, value -> text = text.replace("{$i}", value.toString()) }
    return text
}

/** Order of the translations: English, Russian, Turkish. */
internal object Texts {
    val table: Map<String, Array<String>> by lazy {
        HashMap<String, Array<String>>().apply { part0(this); part1(this); part2(this); part3(this); part4(this); part5(this); part6(this) }
    }

    private fun part0(into: HashMap<String, Array<String>>) {
        into["Absturz der Slicer-Engine (nativ)"] = arrayOf(
            "Slicer engine crashed (native)",
            "Сбой ядра слайсера (нативный)",
            "Dilimleme motoru çöktü (yerel)",
        )
        into["App reagierte nicht mehr (ANR)"] = arrayOf(
            "App stopped responding (ANR)",
            "Приложение не отвечало (ANR)",
            "Uygulama yanıt vermedi (ANR)",
        )
        into["SVG für den Import optimiert."] = arrayOf(
            "SVG optimized for import.",
            "SVG оптимизирован для импорта.",
            "SVG içe aktarım için iyileştirildi.",
        )
        into["Ordner konnte nicht angelegt werden."] = arrayOf(
            "The folder could not be created.",
            "Не удалось создать папку.",
            "Klasör oluşturulamadı.",
        )
        into["Die Druckplattenansicht ist nicht verfügbar."] = arrayOf(
            "The build plate view is not available.",
            "Вид стола недоступен.",
            "Tabla görünümü kullanılamıyor.",
        )
        into["Für STEP/STP-Import müssen die Netzparameter angegeben werden."] = arrayOf(
            "Mesh parameters are required for STEP/STP import.",
            "Для импорта STEP/STP нужны параметры сетки.",
            "STEP/STP içe aktarımı için ağ parametreleri gerekir.",
        )
        into["STEP-Netzparameter dürfen nur für STEP/STP-Dateien verwendet werden."] = arrayOf(
            "STEP mesh parameters may only be used for STEP/STP files.",
            "Параметры сетки STEP применимы только к файлам STEP/STP.",
            "STEP ağ parametreleri yalnızca STEP/STP dosyalarında kullanılabilir.",
        )
        into["Der Orca-Kern hat kein Modell zurückgegeben."] = arrayOf(
            "The Orca core returned no model.",
            "Ядро Orca не вернуло модель.",
            "Orca çekirdeği model döndürmedi.",
        )
        into["Es wurde kein Dateipfad zum Modell angegeben."] = arrayOf(
            "No file path to the model was given.",
            "Не указан путь к модели.",
            "Model için dosya yolu verilmedi.",
        )
        into["Die ausgewählte Druckplatte ist ungültig."] = arrayOf(
            "The selected build plate is invalid.",
            "Выбранный стол недействителен.",
            "Seçilen tabla geçersiz.",
        )
        into["Die Modelldatei wurde nicht gefunden oder ist kein lesbares Dateiformat."] = arrayOf(
            "The model file was not found or is not a readable format.",
            "Файл модели не найден или его формат не читается.",
            "Model dosyası bulunamadı veya okunabilir biçimde değil.",
        )
        into["Die Modelldatei kann nicht gelesen werden. Prüfe den Speicherzugriff."] = arrayOf(
            "The model file cannot be read. Check storage access.",
            "Файл модели не читается. Проверьте доступ к хранилищу.",
            "Model dosyası okunamıyor. Depolama erişimini kontrol edin.",
        )
        into["Der native Orca-Kern konnte das Modell nicht laden. Prüfe die Gerätearchitektur und die mitgelieferten Bibliotheken."] = arrayOf(
            "The native Orca core could not load the model. Check the device architecture and the bundled libraries.",
            "Ядро Orca не смогло загрузить модель. Проверьте архитектуру устройства и библиотеки.",
            "Yerel Orca çekirdeği modeli yükleyemedi. Cihaz mimarisini ve kitaplıkları kontrol edin.",
        )
        into["Die STL enthält nach der Reparatur keine zusammenhängenden, druckbaren Flächen. Repariere das Modell in einem Desktop-Slicer und exportiere es erneut als STL oder 3MF."] = arrayOf(
            "After repair the STL has no connected, printable surfaces. Repair the model in a desktop slicer and export it again as STL or 3MF.",
            "После исправления в STL нет связных печатаемых поверхностей. Исправьте модель в настольном слайсере и экспортируйте снова в STL или 3MF.",
            "Onarımdan sonra STL’de bağlı, yazdırılabilir yüzey yok. Modeli masaüstü dilimleyicide onarıp STL veya 3MF olarak yeniden dışa aktarın.",
        )
        into["Das Modell konnte nicht geladen werden. Prüfe, ob die Datei beschädigt oder unvollständig ist."] = arrayOf(
            "The model could not be loaded. Check whether the file is damaged or incomplete.",
            "Не удалось загрузить модель. Возможно, файл повреждён или неполон.",
            "Model yüklenemedi. Dosyanın bozuk veya eksik olup olmadığını kontrol edin.",
        )
        into["Die lineare Abweichung muss zwischen 0,0001 und 1 mm liegen."] = arrayOf(
            "Linear deviation must be between 0.0001 and 1 mm.",
            "Линейное отклонение должно быть от 0,0001 до 1 мм.",
            "Doğrusal sapma 0,0001 ile 1 mm arasında olmalıdır.",
        )
        into["Die Winkelschrittweite muss zwischen 0,01 und 1,5 rad liegen."] = arrayOf(
            "Angular deviation must be between 0.01 and 1.5 rad.",
            "Угловое отклонение должно быть от 0,01 до 1,5 рад.",
            "Açısal sapma 0,01 ile 1,5 rad arasında olmalıdır.",
        )
        into["Der native Orca-Kern hat keine Profileinstellungen geliefert"] = arrayOf(
            "The native Orca core returned no profile settings",
            "Ядро Orca не вернуло настройки профиля",
            "Yerel Orca çekirdeği profil ayarı döndürmedi",
        )
        into["Der native Orca-Kern konnte nicht geladen werden. Prüfe die Gerätearchitektur und die mitgelieferten Bibliotheken."] = arrayOf(
            "The native Orca core could not be loaded. Check the device architecture and the bundled libraries.",
            "Не удалось загрузить ядро Orca. Проверьте архитектуру устройства и библиотеки.",
            "Yerel Orca çekirdeği yüklenemedi. Cihaz mimarisini ve kitaplıkları kontrol edin.",
        )
        into["Das Orca-Einstellungsschema konnte nicht geladen werden: {0}"] = arrayOf(
            "The Orca settings schema could not be loaded: {0}",
            "Не удалось загрузить схему настроек Orca: {0}",
            "Orca ayar şeması yüklenemedi: {0}",
        )
        into["Das Orca-Einstellungsschema konnte nicht geladen werden."] = arrayOf(
            "The Orca settings schema could not be loaded.",
            "Не удалось загрузить схему настроек Orca.",
            "Orca ayar şeması yüklenemedi.",
        )
        into["Wähle Schraube, Mutter oder Scheibe aus."] = arrayOf(
            "Choose screw, nut or washer.",
            "Выберите винт, гайку или шайбу.",
            "Vida, somun veya pul seçin.",
        )
        into["Wähle eine metrische Größe aus."] = arrayOf(
            "Choose a metric size.",
            "Выберите метрический размер.",
            "Metrik ölçü seçin.",
        )
        into["Die Schraubenlänge muss zwischen 3 und 160 mm liegen."] = arrayOf(
            "The screw length must be between 3 and 160 mm.",
            "Длина винта: от 3 до 160 мм.",
            "Vida uzunluğu 3 ile 160 mm arasında olmalıdır.",
        )
        into["Die Gewindesteigung passt nicht zur gewählten Größe."] = arrayOf(
            "The thread pitch does not fit the selected size.",
            "Шаг резьбы не подходит к размеру.",
            "Diş adımı seçilen ölçüye uymuyor.",
        )
        into["Die Kopfhöhe passt nicht zur gewählten Größe."] = arrayOf(
            "The head height does not fit the selected size.",
            "Высота головки не подходит к размеру.",
            "Baş yüksekliği seçilen ölçüye uymuyor.",
        )
        into["Die Schlüsselweite passt nicht zur gewählten Größe."] = arrayOf(
            "The width across flats does not fit the selected size.",
            "Размер под ключ не подходит к размеру.",
            "Anahtar ağzı seçilen ölçüye uymuyor.",
        )
        into["Mutternmaße liegen außerhalb des zulässigen Bereichs."] = arrayOf(
            "Nut dimensions are outside the permitted range.",
            "Размеры гайки вне допустимых пределов.",
            "Somun ölçüleri izin verilen aralığın dışında.",
        )
        into["Die Sechskantwand ist zu dünn. Vergrößere die Schlüsselweite oder verringere das Spiel."] = arrayOf(
            "The hex wall is too thin. Increase the width across flats or reduce the clearance.",
            "Стенка шестигранника слишком тонкая. Увеличьте размер под ключ или уменьшите зазор.",
            "Altıgen duvar çok ince. Anahtar ağzını büyütün veya boşluğu azaltın.",
        )
        into["Außendurchmesser oder Dicke liegt außerhalb des zulässigen Bereichs."] = arrayOf(
            "Outer diameter or thickness is outside the permitted range.",
            "Наружный диаметр или толщина вне допустимых пределов.",
            "Dış çap veya kalınlık izin verilen aralığın dışında.",
        )
        into["Der Scheibenrand muss mindestens 0,4 mm breit sein."] = arrayOf(
            "The washer rim must be at least 0.4 mm wide.",
            "Кромка шайбы должна быть не уже 0,4 мм.",
            "Pul kenarı en az 0,4 mm olmalıdır.",
        )
        into["Diese SVG-Datei ist zu groß für den mobilen Import (maximal 5 MB)."] = arrayOf(
            "This SVG file is too large for mobile import (5 MB maximum).",
            "Файл SVG слишком велик для импорта на телефоне (до 5 МБ).",
            "Bu SVG dosyası mobil içe aktarım için çok büyük (en fazla 5 MB).",
        )
        into["Diese SVG enthält {0} Konturpunkte und ist für den mobilen Import zu detailliert."] = arrayOf(
            "This SVG contains {0} contour points and is too detailed for mobile import.",
            "SVG содержит точек контура: {0}; это слишком много для телефона.",
            "Bu SVG {0} kontur noktası içeriyor ve mobil içe aktarım için çok ayrıntılı.",
        )
        into["Die SVG-Datei ist beschädigt oder kann nicht sicher gelesen werden."] = arrayOf(
            "The SVG file is damaged or cannot be read safely.",
            "Файл SVG повреждён или не читается безопасно.",
            "SVG dosyası bozuk veya güvenle okunamıyor.",
        )
        into["Die SVG enthält überwiegend Kurven oder andere nicht vereinfachbare Elemente. Bitte exportiere sie in einer gröberen Detailstufe."] = arrayOf(
            "The SVG mostly contains curves or other elements that cannot be simplified. Export it with coarser detail.",
            "SVG состоит в основном из кривых и элементов, которые нельзя упростить. Экспортируйте его грубее.",
            "SVG çoğunlukla sadeleştirilemeyen eğriler içeriyor. Daha kaba ayrıntıyla dışa aktarın.",
        )
        into["Die vereinfachte SVG-Datei konnte nicht gespeichert werden."] = arrayOf(
            "The simplified SVG file could not be saved.",
            "Не удалось сохранить упрощённый SVG.",
            "Sadeleştirilmiş SVG kaydedilemedi.",
        )
        into["Die Datei enthält kein gültiges SVG-Bild."] = arrayOf(
            "The file contains no valid SVG image.",
            "В файле нет корректного SVG.",
            "Dosyada geçerli SVG görseli yok.",
        )
        into["Die Datei enthält kein lesbares SVG-Bild."] = arrayOf(
            "The file contains no readable SVG image.",
            "В файле нет читаемого SVG.",
            "Dosyada okunabilir SVG görseli yok.",
        )
        into["Externe XML-Entitäten sind deaktiviert."] = arrayOf(
            "External XML entities are disabled.",
            "Внешние сущности XML отключены.",
            "Harici XML varlıkları kapalı.",
        )
        into["Die Datei enthält kein lesbares SVG-Bild (DOCTYPE/ENTITY-Deklarationen sind nicht erlaubt)."] = arrayOf(
            "The file contains no readable SVG image (DOCTYPE/ENTITY declarations are not allowed).",
            "В файле нет читаемого SVG (DOCTYPE/ENTITY не допускаются).",
            "Dosyada okunabilir SVG yok (DOCTYPE/ENTITY bildirimlerine izin verilmez).",
        )
        into["Bild wird vorbereitet …"] = arrayOf(
            "Preparing image …",
            "Подготовка изображения …",
            "Görsel hazırlanıyor …",
        )
        into["Ergebnis wird geprüft …"] = arrayOf(
            "Checking result …",
            "Проверка результата …",
            "Sonuç denetleniyor …",
        )
        into["Welche STL-Datei möchtest du speichern?"] = arrayOf(
            "Which STL file do you want to save?",
            "Какой файл STL сохранить?",
            "Hangi STL dosyası kaydedilsin?",
        )
        into["Die erzeugte 3MF-Datei ist unvollständig."] = arrayOf(
            "The created 3MF file is incomplete.",
            "Созданный файл 3MF неполный.",
            "Oluşturulan 3MF dosyası eksik.",
        )
        into["Die erzeugte Datei ist leer oder fehlt."] = arrayOf(
            "The created file is empty or missing.",
            "Созданный файл пуст или отсутствует.",
            "Oluşturulan dosya boş veya yok.",
        )
        into["Die erzeugte Datei ist leer oder unvollständig."] = arrayOf(
            "The created file is empty or incomplete.",
            "Созданный файл пуст или неполон.",
            "Oluşturulan dosya boş veya eksik.",
        )
        into["Die STL-Datei enthält keine gültigen Dreiecke."] = arrayOf(
            "The STL file contains no valid triangles.",
            "В файле STL нет корректных треугольников.",
            "STL dosyasında geçerli üçgen yok.",
        )
        into["Die STL-Datei ist beschädigt oder enthält kein vollständiges Modell."] = arrayOf(
            "The STL file is damaged or contains no complete model.",
            "Файл STL повреждён или модель неполная.",
            "STL dosyası bozuk veya model eksik.",
        )
        into["Die STL-Geometrie enthält ungültige Koordinaten."] = arrayOf(
            "The STL geometry contains invalid coordinates.",
            "Геометрия STL содержит неверные координаты.",
            "STL geometrisi geçersiz koordinat içeriyor.",
        )
        into["Das Modell hat keine sinnvollen Abmessungen."] = arrayOf(
            "The model has no usable dimensions.",
            "У модели нет пригодных размеров.",
            "Modelin kullanılabilir ölçüsü yok.",
        )
        into["Die SVG-Datei enthält keine verwertbare Kontur."] = arrayOf(
            "The SVG file contains no usable outline.",
            "В файле SVG нет пригодного контура.",
            "SVG dosyasında kullanılabilir kontur yok.",
        )
        into["Die erzeugte Bilddatei ist ungültig oder leer."] = arrayOf(
            "The created image file is invalid or empty.",
            "Созданное изображение неверно или пусто.",
            "Oluşturulan görsel geçersiz veya boş.",
        )
        into["Die Zieldatei konnte nicht geöffnet werden."] = arrayOf(
            "The target file could not be opened.",
            "Не удалось открыть целевой файл.",
            "Hedef dosya açılamadı.",
        )
        into["Das Bild konnte nicht gespeichert werden."] = arrayOf(
            "The image could not be saved.",
            "Не удалось сохранить изображение.",
            "Görsel kaydedilemedi.",
        )
        into["Das Bild kann nicht geöffnet werden."] = arrayOf(
            "The image cannot be opened.",
            "Не удалось открыть изображение.",
            "Görsel açılamıyor.",
        )
        into["Das Bildformat wird nicht unterstützt oder die Datei ist beschädigt."] = arrayOf(
            "The image format is not supported or the file is damaged.",
            "Формат не поддерживается или файл повреждён.",
            "Görsel biçimi desteklenmiyor veya dosya bozuk.",
        )
        into["Das Bild konnte nicht decodiert werden."] = arrayOf(
            "The image could not be decoded.",
            "Не удалось декодировать изображение.",
            "Görsel çözülemedi.",
        )
        into["Das Bild enthält zu viele feine Konturen. Verwende ein einfacheres Logo oder eine kontrastreichere Silhouette."] = arrayOf(
            "The image contains too many fine outlines. Use a simpler logo or a silhouette with more contrast.",
            "В изображении слишком много мелких контуров. Возьмите логотип проще или более контрастный силуэт.",
            "Görselde çok fazla ince kontur var. Daha basit bir logo veya daha kontrastlı bir siluet kullanın.",
        )
        into["Der Zwischenspeicher ist nicht verfügbar."] = arrayOf(
            "The cache is not available.",
            "Кэш недоступен.",
            "Önbellek kullanılamıyor.",
        )
        into["Kein Export geöffnet."] = arrayOf(
            "No export is open.",
            "Экспорт не открыт.",
            "Açık dışa aktarım yok.",
        )
    }

    private fun part1(into: HashMap<String, Array<String>>) {
        into["Der Export ist leer."] = arrayOf(
            "The export is empty.",
            "Экспорт пуст.",
            "Dışa aktarım boş.",
        )
        into["Kromacut konnte die Datei nicht speichern."] = arrayOf(
            "Kromacut could not save the file.",
            "Kromacut не смог сохранить файл.",
            "Kromacut dosyayı kaydedemedi.",
        )
        into["Für diesen Drucker läuft bereits ein Upload oder Druckstart. Bitte warte, bis der Auftrag abgeschlossen ist."] = arrayOf(
            "An upload or print start is already running for this printer. Wait until it is finished.",
            "Для этого принтера уже идёт загрузка или запуск печати. Дождитесь завершения.",
            "Bu yazıcıda zaten bir yükleme veya baskı başlatma sürüyor. Bitmesini bekleyin.",
        )
        into["Keine Druckdatei vorhanden. Bitte neu slicen."] = arrayOf(
            "There is no print file. Slice again.",
            "Нет файла печати. Нарежьте заново.",
            "Baskı dosyası yok. Yeniden dilimleyin.",
        )
        into["Die Druckdatei fehlt ("] = arrayOf(
            "The print file is missing (",
            "Файл печати отсутствует (",
            "Baskı dosyası yok (",
        )
        into["). Bitte neu slicen."] = arrayOf(
            "). Slice again.",
            "). Нарежьте заново.",
            "). Yeniden dilimleyin.",
        )
        into["Die Druckdatei ist leer ("] = arrayOf(
            "The print file is empty (",
            "Файл печати пуст (",
            "Baskı dosyası boş (",
        )
        into["Die Druckdatei kann nicht gelesen werden ("] = arrayOf(
            "The print file cannot be read (",
            "Файл печати не читается (",
            "Baskı dosyası okunamıyor (",
        )
        into["Die Druckeradresse ist ungültig. Prüfe Hostname und Port."] = arrayOf(
            "The printer address is invalid. Check host name and port.",
            "Неверный адрес принтера. Проверьте имя узла и порт.",
            "Yazıcı adresi geçersiz. Ana makine adını ve bağlantı noktasını kontrol edin.",
        )
        into["Der Drucker hat den Datei-Upload nicht bestätigt. Es wurde kein Druck gestartet."] = arrayOf(
            "The printer did not confirm the upload. No print was started.",
            "Принтер не подтвердил загрузку. Печать не запущена.",
            "Yazıcı yüklemeyi onaylamadı. Baskı başlatılmadı.",
        )
        into["Der Drucker hat den Druckstart nicht eindeutig bestätigt."] = arrayOf(
            "The printer did not clearly confirm the print start.",
            "Принтер не дал ясного подтверждения запуска.",
            "Yazıcı baskı başlangıcını net olarak onaylamadı.",
        )
        into["Die Antwort auf den Druckstart war unklar{0}: "] = arrayOf(
            "The answer to the print start was unclear{0}: ",
            "Ответ на запуск печати неясен{0}: ",
            "Baskı başlatma yanıtı belirsizdi{0}: ",
        )
        into["Die Startanfrage konnte nicht eindeutig abgeschlossen werden: {0}."] = arrayOf(
            "The start request could not be completed clearly: {0}.",
            "Запрос запуска не завершился однозначно: {0}.",
            "Başlatma isteği net olarak tamamlanamadı: {0}.",
        )
        into["{0} Druckerstatus konnte nicht abgefragt werden."] = arrayOf(
            "{0} The printer status could not be read.",
            "{0} Не удалось запросить состояние принтера.",
            "{0} Yazıcı durumu sorgulanamadı.",
        )
        into["Druckstatus wird einmalig geprüft …"] = arrayOf(
            "Checking the print status once …",
            "Однократная проверка состояния печати …",
            "Baskı durumu bir kez denetleniyor …",
        )
        into[" Der Druckerstatus konnte nicht gelesen werden."] = arrayOf(
            " The printer status could not be read.",
            " Не удалось прочитать состояние принтера.",
            " Yazıcı durumu okunamadı.",
        )
        into["{0}{1} Es wurde kein weiterer Startbefehl gesendet; prüfe den Drucker, bevor du erneut startest."] = arrayOf(
            "{0}{1} No further start command was sent; check the printer before you start again.",
            "{0}{1} Повторная команда запуска не отправлялась; проверьте принтер перед новым запуском.",
            "{0}{1} Başka başlatma komutu gönderilmedi; yeniden başlatmadan önce yazıcıyı kontrol edin.",
        )
        into["{0} Die Statusabfrage ist fehlgeschlagen ({1}). Es wurde kein weiterer Startbefehl gesendet; prüfe den Drucker, bevor du erneut startest."] = arrayOf(
            "{0} The status query failed ({1}). No further start command was sent; check the printer before you start again.",
            "{0} Запрос состояния не удался ({1}). Повторная команда запуска не отправлялась; проверьте принтер перед новым запуском.",
            "{0} Durum sorgusu başarısız ({1}). Başka başlatma komutu gönderilmedi; yeniden başlatmadan önce yazıcıyı kontrol edin.",
        )
        into["{0} Die Statusabfrage konnte nicht ausgeführt werden. Es wurde kein weiterer Startbefehl gesendet."] = arrayOf(
            "{0} The status query could not be run. No further start command was sent.",
            "{0} Не удалось выполнить запрос состояния. Повторная команда запуска не отправлялась.",
            "{0} Durum sorgusu yapılamadı. Başka başlatma komutu gönderilmedi.",
        )
        into["Modell: %.1f × %.1f × %.1f mm · %d Objekt(e)\n"] = arrayOf(
            "Model: %.1f × %.1f × %.1f mm · %d object(s)\n",
            "Модель: %.1f × %.1f × %.1f мм · объектов: %d\n",
            "Model: %.1f × %.1f × %.1f mm · %d nesne\n",
        )
        into["Düse: %.2f mm · Schichthöhe: %.2f mm\n"] = arrayOf(
            "Nozzle: %.2f mm · Layer height: %.2f mm\n",
            "Сопло: %.2f мм · Высота слоя: %.2f мм\n",
            "Nozul: %.2f mm · Katman yüksekliği: %.2f mm\n",
        )
        into["Wände: "] = arrayOf(
            "Walls: ",
            "Стенки: ",
            "Duvarlar: ",
        )
        into["Support: "] = arrayOf(
            "Support: ",
            "Поддержки: ",
            "Destek: ",
        )
        into[" · Naht: "] = arrayOf(
            " · Seam: ",
            " · Шов: ",
            " · Dikiş: ",
        )
        into["Warum diese Einstellungen?\n"] = arrayOf(
            "Why these settings?\n",
            "Почему такие настройки?\n",
            "Neden bu ayarlar?\n",
        )
        into["\nHinweise\n"] = arrayOf(
            "\nNotes\n",
            "\nПримечания\n",
            "\nNotlar\n",
        )
        into["Konkrete Änderungen\n"] = arrayOf(
            "Actual changes\n",
            "Конкретные изменения\n",
            "Yapılan değişiklikler\n",
        )
        into["Die aktuellen Orca-Einstellungen passen bereits zu dieser Auswahl.\n"] = arrayOf(
            "The current Orca settings already match this selection.\n",
            "Текущие настройки Orca уже подходят.\n",
            "Geçerli Orca ayarları bu seçime zaten uygun.\n",
        )
        into["Schichthöhe"] = arrayOf(
            "Layer height",
            "Высота слоя",
            "Katman yüksekliği",
        )
        into["Wandlinien"] = arrayOf(
            "Wall lines",
            "Линии стенок",
            "Duvar çizgileri",
        )
        into["Fülldichte"] = arrayOf(
            "Infill density",
            "Плотность заполнения",
            "Dolgu yoğunluğu",
        )
        into["Füllmuster"] = arrayOf(
            "Infill pattern",
            "Рисунок заполнения",
            "Dolgu deseni",
        )
        into["Wandgenerator"] = arrayOf(
            "Wall generator",
            "Генератор стенок",
            "Duvar üreteci",
        )
        into["Dünne Wände erkennen"] = arrayOf(
            "Detect thin walls",
            "Обнаруживать тонкие стенки",
            "İnce duvarları algıla",
        )
        into["Zusätzliche Wände an Überhängen"] = arrayOf(
            "Extra walls on overhangs",
            "Доп. стенки на нависаниях",
            "Çıkıntılarda ek duvar",
        )
        into["Spiralvasenmodus"] = arrayOf(
            "Spiral vase mode",
            "Спиральная ваза",
            "Spiral vazo modu",
        )
        into["Obere Schichten"] = arrayOf(
            "Top layers",
            "Верхние слои",
            "Üst katmanlar",
        )
        into["Untere Schichten"] = arrayOf(
            "Bottom layers",
            "Нижние слои",
            "Alt katmanlar",
        )
        into["Stützen"] = arrayOf(
            "Supports",
            "Поддержки",
            "Destekler",
        )
        into["Stütztyp"] = arrayOf(
            "Support type",
            "Тип поддержек",
            "Destek türü",
        )
        into["Stützen nur vom Druckbett"] = arrayOf(
            "Supports from build plate only",
            "Поддержки только от стола",
            "Yalnızca tabladan destek",
        )
        into["Stütz-Kontaktschichten"] = arrayOf(
            "Support interface layers",
            "Слои связи поддержек",
            "Destek arayüz katmanları",
        )
        into["Nahtposition"] = arrayOf(
            "Seam position",
            "Положение шва",
            "Dikiş konumu",
        )
        into["Außenwandgeschwindigkeit"] = arrayOf(
            "Outer wall speed",
            "Скорость внешней стенки",
            "Dış duvar hızı",
        )
        into["Deckflächen-Geschwindigkeit"] = arrayOf(
            "Top surface speed",
            "Скорость верхней поверхности",
            "Üst yüzey hızı",
        )
        into["Druckbettrand"] = arrayOf(
            "Brim",
            "Кайма",
            "Brim",
        )
        into["Brückenfluss"] = arrayOf(
            "Bridge flow",
            "Поток мостов",
            "Köprü akışı",
        )
        into["Brückengeschwindigkeit"] = arrayOf(
            "Bridge speed",
            "Скорость мостов",
            "Köprü hızı",
        )
        into["Elefantenfußausgleich"] = arrayOf(
            "Elephant foot compensation",
            "Компенсация слоновьей ноги",
            "Fil ayağı telafisi",
        )
        into[" Schichten"] = arrayOf(
            " layers",
            " сл.",
            " katman",
        )
        into["Ein"] = arrayOf(
            "On",
            "Вкл.",
            "Açık",
        )
        into["Aus"] = arrayOf(
            "Off",
            "Выкл.",
            "Kapalı",
        )
        into["Linien"] = arrayOf(
            "Lines",
            "Линии",
            "Çizgiler",
        )
        into["Tree (automatisch)"] = arrayOf(
            "Tree (automatic)",
            "Дерево (авто)",
            "Ağaç (otomatik)",
        )
        into["Standard (automatisch)"] = arrayOf(
            "Normal (automatic)",
            "Обычные (авто)",
            "Normal (otomatik)",
        )
        into["Rückseite"] = arrayOf(
            "Back",
            "Сзади",
            "Arka",
        )
        into["Ausgerichtet"] = arrayOf(
            "Aligned",
            "Выровненный",
            "Hizalı",
        )
        into["Automatisch"] = arrayOf(
            "Automatic",
            "Авто",
            "Otomatik",
        )
        into["Keiner"] = arrayOf(
            "None",
            "Нет",
            "Yok",
        )
        into["Die Schichthöhe %.2f mm berücksichtigt die Düse mit %.2f mm und die gewählte Priorität %s."] = arrayOf(
            "The layer height of %.2f mm takes the %.2f mm nozzle and the chosen priority %s into account.",
            "Высота слоя %.2f мм учитывает сопло %.2f мм и выбранный приоритет %s.",
            "%.2f mm katman yüksekliği, %.2f mm nozulu ve seçilen %s önceliğini dikkate alır.",
        )
    }

    private fun part2(into: HashMap<String, Array<String>>) {
        into["Der Vasenmodus erzeugt eine durchgehende Außenkontur ohne Infill und Deckschichten."] = arrayOf(
            "Vase mode creates one continuous outer contour without infill and top layers.",
            "Режим вазы создаёт непрерывный контур без заполнения и верхних слоёв.",
            "Vazo modu dolgusuz ve üst katmansız kesintisiz bir dış kontur oluşturur.",
        )
        into["Zusätzliche Perimeter tragen Lasten meist effizienter als extrem hohes Infill."] = arrayOf(
            "Extra perimeters usually carry loads more efficiently than very high infill.",
            "Дополнительные стенки обычно держат нагрузку лучше, чем очень плотное заполнение.",
            "Ek duvarlar yükü genellikle çok yüksek dolgudan daha verimli taşır.",
        )
        into["Feine Layer und langsame Außenwände priorisieren sichtbare Details."] = arrayOf(
            "Fine layers and slow outer walls favor visible detail.",
            "Тонкие слои и медленные внешние стенки улучшают видимые детали.",
            "İnce katmanlar ve yavaş dış duvarlar görünür ayrıntıyı öne çıkarır.",
        )
        into["Moderates Infill begrenzt Zeit und Material, während die Wände die Außenfläche tragen."] = arrayOf(
            "Moderate infill limits time and material while the walls carry the outer surface.",
            "Умеренное заполнение экономит время и материал, поверхность держат стенки.",
            "Orta dolgu süreyi ve malzemeyi sınırlar, dış yüzeyi duvarlar taşır.",
        )
        into["%d Wandlinien ergeben bei etwa %.2f mm Linienbreite rund %.2f mm Wandstärke."] = arrayOf(
            "%d wall lines at about %.2f mm line width give roughly %.2f mm wall thickness.",
            "Линий стенки: %d при ширине около %.2f мм дают толщину примерно %.2f мм.",
            "%d duvar çizgisi yaklaşık %.2f mm genişlikte kabaca %.2f mm duvar kalınlığı verir.",
        )
        into["Tree-Support vom Druckbett reduziert Kontaktspuren auf sichtbaren Flächen."] = arrayOf(
            "Tree supports from the build plate leave fewer marks on visible surfaces.",
            "Древовидные поддержки от стола оставляют меньше следов на видимых поверхностях.",
            "Tabladan ağaç destek, görünür yüzeylerde daha az iz bırakır.",
        )
        into["Für diesen Zweck und das erkannte Seitenverhältnis sind keine zusätzlichen Stützen vorgesehen."] = arrayOf(
            "No extra supports are planned for this purpose and the detected proportions.",
            "Для этой цели и пропорций дополнительные поддержки не нужны.",
            "Bu amaç ve algılanan oranlar için ek destek öngörülmüyor.",
        )
        into["nächste geeignete Kante"] = arrayOf(
            "nearest suitable edge",
            "ближайшее подходящее ребро",
            "en yakın uygun kenar",
        )
        into["Die Naht wird mit Orcas Seam-Strategie von den bevorzugten Sichtflächen weggelegt."] = arrayOf(
            "Orca’s seam strategy moves the seam away from the preferred visible surfaces.",
            "Стратегия шва Orca уводит шов с видимых поверхностей.",
            "Orca’nın dikiş stratejisi dikişi görünür yüzeylerden uzaklaştırır.",
        )
        into["Die Naht wird ausgerichtet, damit die Außenkontur konsistent bleibt."] = arrayOf(
            "The seam is aligned so the outer contour stays consistent.",
            "Шов выравнивается, чтобы контур оставался ровным.",
            "Dış kontur tutarlı kalsın diye dikiş hizalanır.",
        )
        into["{0} obere und untere Schichten sorgen für geschlossene Deck- und Bodenflächen."] = arrayOf(
            "{0} top and bottom layers close the upper and lower surfaces.",
            "Верхних и нижних слоёв: {0} — они закрывают верх и низ.",
            "{0} üst ve alt katman, üst ve alt yüzeyleri kapatır.",
        )
        into["Die erkannte schlanke oder breite Grundform aktiviert Orcas Auto-Brim als zusätzliche Haftreserve."] = arrayOf(
            "The slender or wide base detected turns on Orca’s auto brim for extra adhesion.",
            "Узкое или широкое основание включает автокайму Orca для лучшей адгезии.",
            "Algılanan ince veya geniş taban, ek tutunma için Orca’nın otomatik brim’ini açar.",
        )
        into["Die Geometrie benötigt nach der schnellen Formprüfung keinen zusätzlichen Brim."] = arrayOf(
            "A quick shape check shows the geometry needs no extra brim.",
            "По быстрой проверке формы дополнительная кайма не нужна.",
            "Hızlı şekil denetimine göre ek brim gerekmiyor.",
        )
        into["Brückenfluss und -geschwindigkeit sind auf das aktive Material {0} abgestimmt."] = arrayOf(
            "Bridge flow and speed are tuned to the active material {0}.",
            "Поток и скорость мостов подобраны под материал {0}.",
            "Köprü akışı ve hızı etkin {0} malzemesine göre ayarlandı.",
        )
        into["Kontrollierte Außenwandgeschwindigkeit verbessert die Wiederholbarkeit maßkritischer Flächen."] = arrayOf(
            "A controlled outer wall speed improves repeatability of dimension-critical surfaces.",
            "Контролируемая скорость внешней стенки повышает точность важных размеров.",
            "Kontrollü dış duvar hızı, ölçü açısından kritik yüzeylerin tekrarlanabilirliğini artırır.",
        )
        into["Sehr kleine Geometrie erkannt. Für feinste Details kann eine 0,2-mm-Düse geeigneter sein; die Hardware wird nicht automatisch geändert."] = arrayOf(
            "Very small geometry detected. A 0.2 mm nozzle may suit the finest detail better; the hardware is not changed automatically.",
            "Обнаружена очень мелкая геометрия. Для тонких деталей лучше сопло 0,2 мм; оборудование автоматически не меняется.",
            "Çok küçük geometri algılandı. En ince ayrıntılar için 0,2 mm nozul daha uygun olabilir; donanım otomatik değiştirilmez.",
        )
        into["Es befindet sich kein analysierbares Objekt auf der aktiven Platte."] = arrayOf(
            "There is no object on the active plate that can be analyzed.",
            "На активном столе нет объекта для анализа.",
            "Etkin tablada incelenebilir nesne yok.",
        )
        into["Qualität"] = arrayOf(
            "Quality",
            "Качество",
            "Kalite",
        )
        into["Stabilität"] = arrayOf(
            "Stability",
            "Прочность",
            "Sağlamlık",
        )
        into["Maßhaltigkeit"] = arrayOf(
            "Dimensional accuracy",
            "Точность размеров",
            "Ölçü doğruluğu",
        )
        into["Ein anderes Modell wird gerade geladen."] = arrayOf(
            "Another model is being loaded.",
            "Загружается другая модель.",
            "Başka bir model yükleniyor.",
        )
        into["Schriftart konnte nicht geladen werden"] = arrayOf(
            "Font could not be loaded",
            "Не удалось загрузить шрифт",
            "Yazı tipi yüklenemedi",
        )
        into["Zu wenig freier Arbeitsspeicher. Schließe andere Apps und versuche es erneut."] = arrayOf(
            "Not enough free memory. Close other apps and try again.",
            "Недостаточно свободной памяти. Закройте другие приложения и попробуйте снова.",
            "Yeterli boş bellek yok. Diğer uygulamaları kapatıp tekrar deneyin.",
        )
        into["Schraubenlänge"] = arrayOf(
            "Screw length",
            "Длина винта",
            "Vida uzunluğu",
        )
        into["Schlüsselweite"] = arrayOf(
            "Width across flats",
            "Размер под ключ",
            "Anahtar ağzı",
        )
        into["Kopfhöhe"] = arrayOf(
            "Head height",
            "Высота головки",
            "Baş yüksekliği",
        )
        into["Gewindesteigung passt nicht zum Durchmesser."] = arrayOf(
            "The thread pitch does not fit the diameter.",
            "Шаг резьбы не подходит к диаметру.",
            "Diş adımı çapa uymuyor.",
        )
        into["Mutternhöhe"] = arrayOf(
            "Nut height",
            "Высота гайки",
            "Somun yüksekliği",
        )
        into["Das Loch ist zu groß; rundherum müssen mindestens 0,9 mm Wandstärke bleiben."] = arrayOf(
            "The hole is too large; at least 0.9 mm of wall must remain all around.",
            "Отверстие слишком большое; вокруг должно остаться не менее 0,9 мм стенки.",
            "Delik çok büyük; çevresinde en az 0,9 mm duvar kalmalıdır.",
        )
        into["Die Sechskantwand wäre zu dünn. Vergrößere die Schlüsselweite oder reduziere das Gewindespiel."] = arrayOf(
            "The hex wall would be too thin. Increase the width across flats or reduce the thread clearance.",
            "Стенка шестигранника будет слишком тонкой. Увеличьте размер под ключ или уменьшите зазор резьбы.",
            "Altıgen duvar çok ince olur. Anahtar ağzını büyütün veya diş boşluğunu azaltın.",
        )
        into["Der Ausgabeordner für die Passprobe konnte nicht erstellt werden."] = arrayOf(
            "The output folder for the fit sample could not be created.",
            "Не удалось создать папку для образца посадки.",
            "Uyum örneği için çıktı klasörü oluşturulamadı.",
        )
        into["Die Passprobe wäre zu groß."] = arrayOf(
            "The fit sample would be too large.",
            "Образец посадки слишком велик.",
            "Uyum örneği çok büyük olur.",
        )
        into["Die STL-Passprobe ist unvollständig."] = arrayOf(
            "The fit sample STL is incomplete.",
            "STL образца посадки неполный.",
            "Uyum örneği STL’si eksik.",
        )
        into["Die STL-Passprobe hat eine ungültige Facettenanzahl."] = arrayOf(
            "The fit sample STL has an invalid facet count.",
            "В STL образца неверное число граней.",
            "Uyum örneği STL’sinde yüzey sayısı geçersiz.",
        )
        into["Scheiben-Außendurchmesser"] = arrayOf(
            "Washer outer diameter",
            "Наружный диаметр шайбы",
            "Pul dış çapı",
        )
        into["Scheibendicke"] = arrayOf(
            "Washer thickness",
            "Толщина шайбы",
            "Pul kalınlığı",
        )
        into["Der Rand wäre zu schmal. Verkleinere das Loch oder vergrößere die Scheibe."] = arrayOf(
            "The rim would be too narrow. Make the hole smaller or the washer larger.",
            "Кромка слишком узкая. Уменьшите отверстие или увеличьте шайбу.",
            "Kenar çok dar olur. Deliği küçültün veya pulu büyütün.",
        )
        into["Das Gewinde wäre für die mobile Erzeugung zu fein. Verkürze das Teil oder wähle eine größere Gewindesteigung."] = arrayOf(
            "The thread would be too fine to create on a phone. Shorten the part or choose a larger pitch.",
            "Резьба слишком мелкая для телефона. Укоротите деталь или выберите больший шаг.",
            "Diş mobil üretim için çok ince olur. Parçayı kısaltın veya daha büyük adım seçin.",
        )
        into["{0}: zulässig sind {1} bis {2} mm."] = arrayOf(
            "{0}: {1} to {2} mm are permitted.",
            "{0}: допустимо от {1} до {2} мм.",
            "{0}: {1} ile {2} mm arasında olabilir.",
        )
        into["Die Druckeradresse liefert eine Webseite statt einer API-Antwort. Hosttyp und Port prüfen; es wurde kein Druck gestartet."] = arrayOf(
            "The printer address returns a web page instead of an API answer. Check host type and port; no print was started.",
            "По адресу принтера открывается веб-страница, а не ответ API. Проверьте тип узла и порт; печать не запущена.",
            "Yazıcı adresi API yanıtı yerine web sayfası veriyor. Ana makine türünü ve bağlantı noktasını kontrol edin; baskı başlatılmadı.",
        )
        into["Der Drucker hat einen Fehler gemeldet."] = arrayOf(
            "The printer reported an error.",
            "Принтер сообщил об ошибке.",
            "Yazıcı hata bildirdi.",
        )
        into["Der Drucker hat den Auftrag abgelehnt."] = arrayOf(
            "The printer rejected the job.",
            "Принтер отклонил задание.",
            "Yazıcı işi reddetti.",
        )
        into["Die Druckerantwort ist zu groß. Hosttyp und Port prüfen."] = arrayOf(
            "The printer’s answer is too large. Check host type and port.",
            "Ответ принтера слишком велик. Проверьте тип узла и порт.",
            "Yazıcı yanıtı çok büyük. Ana makine türünü ve bağlantı noktasını kontrol edin.",
        )
        into["Druckstart nicht bestätigt. Druckerstatus prüfen, bevor du erneut sendest."] = arrayOf(
            "Print start not confirmed. Check the printer before sending again.",
            "Запуск печати не подтверждён. Проверьте принтер перед повторной отправкой.",
            "Baskı başlangıcı onaylanmadı. Yeniden göndermeden önce yazıcıyı kontrol edin.",
        )
        into["Gewindesteigung passt nicht zum Durchmesser"] = arrayOf(
            "The thread pitch does not fit the diameter",
            "Шаг резьбы не подходит к диаметру",
            "Diş adımı çapa uymuyor",
        )
        into["Der ausgewählte Ordner wurde nicht mit Schreibzugriff freigegeben."] = arrayOf(
            "The selected folder was not shared with write access.",
            "Для выбранной папки нет доступа на запись.",
            "Seçilen klasöre yazma izni verilmedi.",
        )
        into["Der Speicherordner ist nicht verfügbar."] = arrayOf(
            "The storage folder is not available.",
            "Папка хранения недоступна.",
            "Depolama klasörü kullanılamıyor.",
        )
        into["Der ausgewählte Speicherordner ist ungültig."] = arrayOf(
            "The selected storage folder is invalid.",
            "Выбранная папка недействительна.",
            "Seçilen depolama klasörü geçersiz.",
        )
        into["Der Unterordner „{0}“ konnte nicht erstellt werden."] = arrayOf(
            "The subfolder “{0}” could not be created.",
            "Не удалось создать подпапку «{0}».",
            "“{0}” alt klasörü oluşturulamadı.",
        )
        into["Die Datei konnte im Konverterordner nicht angelegt werden."] = arrayOf(
            "The file could not be created in the converter folder.",
            "Не удалось создать файл в папке конвертера.",
            "Dosya dönüştürücü klasöründe oluşturulamadı.",
        )
        into["Der Speicheranbieter hat keinen Dateistream geöffnet."] = arrayOf(
            "The storage provider opened no file stream.",
            "Поставщик хранилища не открыл поток файла.",
            "Depolama sağlayıcısı dosya akışı açmadı.",
        )
        into["Der Radius ist für die gewählte Bildbreite zu klein."] = arrayOf(
            "The radius is too small for the selected image width.",
            "Радиус слишком мал для ширины изображения.",
            "Yarıçap seçilen görsel genişliği için çok küçük.",
        )
        into["Die Formparameter für das Rundmodell sind ungültig."] = arrayOf(
            "The shape parameters for the round model are invalid.",
            "Параметры круглой модели неверны.",
            "Yuvarlak modelin şekil parametreleri geçersiz.",
        )
        into["Für runde Lithophane ist eine höhere Auflösung erforderlich."] = arrayOf(
            "Round lithophanes need a higher resolution.",
            "Круглым литофаниям нужно более высокое разрешение.",
            "Yuvarlak litofanlar daha yüksek çözünürlük ister.",
        )
        into["Das Rundmodell ist zu groß."] = arrayOf(
            "The round model is too large.",
            "Круглая модель слишком велика.",
            "Yuvarlak model çok büyük.",
        )
        into["Die Maße der Lampenbasis sind ungültig."] = arrayOf(
            "The lamp base dimensions are invalid.",
            "Размеры основания лампы неверны.",
            "Lamba tabanı ölçüleri geçersiz.",
        )
        into["Der Lochdurchmesser ist für dieses Schild zu groß."] = arrayOf(
            "The hole diameter is too large for this sign.",
            "Отверстие слишком велико для этой таблички.",
            "Delik çapı bu plaka için çok büyük.",
        )
        into["Das Schildraster ist für die gewählte Lochgröße zu grob."] = arrayOf(
            "The sign grid is too coarse for the selected hole size.",
            "Сетка таблички слишком груба для такого отверстия.",
            "Plaka ızgarası seçilen delik boyutu için çok kaba.",
        )
        into["Für den Schilder-Satz sind 1 bis 8 Schilder und ein gültiger Abstand nötig."] = arrayOf(
            "The sign set needs 1 to 8 signs and a valid spacing.",
            "Набору нужно от 1 до 8 табличек и верное расстояние.",
            "Etiket seti 1–8 etiket ve geçerli bir aralık ister.",
        )
        into["Der Schilder-Satz ist zu groß für eine STL-Datei."] = arrayOf(
            "The sign set is too large for one STL file.",
            "Набор табличек слишком велик для одного STL.",
            "Etiket seti tek STL dosyası için çok büyük.",
        )
        into["Ein erzeugtes Schild-STL ist unvollständig."] = arrayOf(
            "One created sign STL is incomplete.",
            "Один из созданных STL неполный.",
            "Oluşturulan etiket STL’lerinden biri eksik.",
        )
    }

    private fun part3(into: HashMap<String, Array<String>>) {
        into["Die STL-Datei ist unvollständig."] = arrayOf(
            "The STL file is incomplete.",
            "Файл STL неполный.",
            "STL dosyası eksik.",
        )
        into["Die Box-Maße oder Wandstärken sind ungültig."] = arrayOf(
            "The box dimensions or wall thicknesses are invalid.",
            "Размеры коробки или толщина стенок неверны.",
            "Kutu ölçüleri veya duvar kalınlıkları geçersiz.",
        )
        into["Box und Deckel ergeben eine sehr große Druckfläche. Verkleinere die Box oder wähle „ohne Deckel“."] = arrayOf(
            "Box and lid need a very large print area. Make the box smaller or choose “without lid”.",
            "Коробка с крышкой занимают слишком большую площадь. Уменьшите коробку или выберите «без крышки».",
            "Kutu ve kapak çok büyük baskı alanı istiyor. Kutuyu küçültün veya “kapaksız” seçin.",
        )
        into["Kabeldurchmesser, Clipspalt oder Wandstärke sind ungültig."] = arrayOf(
            "Cable diameter, clip gap or wall thickness is invalid.",
            "Диаметр кабеля, проём или толщина стенки неверны.",
            "Kablo çapı, klips açıklığı veya duvar kalınlığı geçersiz.",
        )
        into["Der Clipspalt lässt sich mit diesen Maßen nicht erzeugen."] = arrayOf(
            "The clip gap cannot be made with these dimensions.",
            "С такими размерами проём клипсы создать нельзя.",
            "Bu ölçülerle klips açıklığı oluşturulamaz.",
        )
        into["Kabeldurchlass-Maße außerhalb des zulässigen Bereichs."] = arrayOf(
            "Cable grommet dimensions are outside the permitted range.",
            "Размеры кабельного ввода вне допустимых пределов.",
            "Kablo geçişi ölçüleri izin verilen aralığın dışında.",
        )
        into["Flansch oder Schraubenlöcher sind für den Kabeldurchlass zu klein."] = arrayOf(
            "Flange or screw holes are too small for the cable opening.",
            "Фланец или отверстия под винты слишком малы.",
            "Flanş veya vida delikleri kablo geçişi için çok küçük.",
        )
        into["Der Kabeldurchlass ist zu hoch für den Generator."] = arrayOf(
            "The cable grommet is too tall for the generator.",
            "Кабельный ввод слишком высок для генератора.",
            "Kablo geçişi üretici için çok yüksek.",
        )
        into["Werkzeugdurchmesser, Fachzahl oder Plattenmaße sind ungültig."] = arrayOf(
            "Tool diameter, holder count or plate dimensions are invalid.",
            "Диаметр инструмента, число держателей или размеры пластины неверны.",
            "Alet çapı, tutucu sayısı veya plaka ölçüleri geçersiz.",
        )
        into["Topf-, Boden- oder Auffangschalenmaße sind ungültig."] = arrayOf(
            "Pot, base or saucer dimensions are invalid.",
            "Размеры горшка, дна или поддона неверны.",
            "Saksı, taban veya tabak ölçüleri geçersiz.",
        )
        into["Wandstärke und Abflussöffnung lassen keinen stabilen Topfboden übrig."] = arrayOf(
            "Wall thickness and drain hole leave no stable pot base.",
            "При такой стенке и дренаже дно горшка будет непрочным.",
            "Duvar kalınlığı ve drenaj deliği sağlam bir taban bırakmıyor.",
        )
        into["Topf und Auffangschale passen mit diesen Maßen nicht nebeneinander auf eine Druckplatte."] = arrayOf(
            "With these dimensions pot and saucer do not fit side by side on one plate.",
            "С такими размерами горшок и поддон не помещаются рядом на одном столе.",
            "Bu ölçülerle saksı ve tabak tek tablaya yan yana sığmaz.",
        )
        into["Smartphone-Ständer-Maße liegen außerhalb des zulässigen Bereichs."] = arrayOf(
            "Phone stand dimensions are outside the permitted range.",
            "Размеры подставки вне допустимых пределов.",
            "Telefon standı ölçüleri izin verilen aralığın dışında.",
        )
        into["Standfußtiefe und Neigung lassen zu wenig Platz für die Geräteauflage."] = arrayOf(
            "Base depth and tilt leave too little room for the device.",
            "При такой глубине и наклоне мало места для устройства.",
            "Taban derinliği ve eğim cihaz için çok az yer bırakıyor.",
        )
        into["Maße für Mehrfachsteckdosen-Halter oder Schraublöcher sind ungültig."] = arrayOf(
            "Dimensions for the power strip holder or its screw holes are invalid.",
            "Размеры держателя удлинителя или отверстий неверны.",
            "Priz tutucu veya vida deliği ölçüleri geçersiz.",
        )
        into["Kabelausschnitt oder Halterfläche ist für die Steckdose zu groß."] = arrayOf(
            "The cable cutout or holder area is too large for the power strip.",
            "Вырез для кабеля или площадь держателя слишком велики.",
            "Kablo açıklığı veya tutucu alanı priz için çok büyük.",
        )
        into["Rahmen, Standfuß oder Kabelöffnung haben ungültige Maße."] = arrayOf(
            "Frame, foot or cable opening have invalid dimensions.",
            "Неверные размеры рамки, подставки или отверстия для кабеля.",
            "Çerçeve, ayak veya kablo açıklığı ölçüleri geçersiz.",
        )
        into["Das STL-Modell ist zu groß."] = arrayOf(
            "The STL model is too large.",
            "Модель STL слишком велика.",
            "STL modeli çok büyük.",
        )
        into["Für den Lithophan-Würfel werden genau vier Bilder benötigt."] = arrayOf(
            "The lithophane cube needs exactly four images.",
            "Для куба нужно ровно четыре изображения.",
            "Litofan küpü tam dört görsel ister.",
        )
        into["Ungültige Würfelmaße."] = arrayOf(
            "Invalid cube dimensions.",
            "Неверные размеры куба.",
            "Küp ölçüleri geçersiz.",
        )
        into["LitoGEN benötigt genau vier Seitenbilder."] = arrayOf(
            "LitoGEN needs exactly four side images.",
            "LitoGEN нужно ровно четыре боковых изображения.",
            "LitoGEN tam dört yan görsel ister.",
        )
        into["Bodenstärke oder Abstand ist außerhalb des sicheren Bereichs."] = arrayOf(
            "Base thickness or spacing is outside the safe range.",
            "Толщина основания или расстояние вне безопасных пределов.",
            "Taban kalınlığı veya aralık güvenli sınırın dışında.",
        )
        into["Das LitoGEN-Modell ist zu groß."] = arrayOf(
            "The LitoGEN model is too large.",
            "Модель LitoGEN слишком велика.",
            "LitoGEN modeli çok büyük.",
        )
        into["Das Lithophan-Bildraster ist ungültig."] = arrayOf(
            "The lithophane image grid is invalid.",
            "Сетка изображения литофании неверна.",
            "Litofan görsel ızgarası geçersiz.",
        )
        into["Breite und Höhe müssen größer als 0 sein."] = arrayOf(
            "Width and height must be greater than 0.",
            "Ширина и высота должны быть больше 0.",
            "Genişlik ve yükseklik 0’dan büyük olmalıdır.",
        )
        into["Die berechnete Wandstärke ist ungültig."] = arrayOf(
            "The calculated wall thickness is invalid.",
            "Рассчитанная толщина стенки неверна.",
            "Hesaplanan duvar kalınlığı geçersiz.",
        )
        into["Die Druckeradresse ist ungültig. Trage die IP-Adresse des Druckers ein."] = arrayOf(
            "The printer address is invalid. Enter the printer’s IP address.",
            "Неверный адрес принтера. Введите его IP-адрес.",
            "Yazıcı adresi geçersiz. Yazıcının IP adresini girin.",
        )
        into["Der Zugriffscode fehlt. Trage ihn im Druckerprofil als API-Key ein (steht am Drucker unter WLAN/Netzwerk)."] = arrayOf(
            "The access code is missing. Enter it as API key in the printer profile (shown on the printer under WLAN/Network).",
            "Нет кода доступа. Введите его в профиле принтера как ключ API (на принтере в разделе WLAN/Сеть).",
            "Erişim kodu eksik. Yazıcı profiline API anahtarı olarak girin (yazıcıda WLAN/Ağ altında).",
        )
        into["Die Druckdatei ist leer oder fehlt."] = arrayOf(
            "The print file is empty or missing.",
            "Файл печати пуст или отсутствует.",
            "Baskı dosyası boş veya yok.",
        )
        into["Anmeldung am Drucker fehlgeschlagen. Prüfe den Zugriffscode ({0})."] = arrayOf(
            "Sign-in to the printer failed. Check the access code ({0}).",
            "Не удалось войти на принтер. Проверьте код доступа ({0}).",
            "Yazıcıda oturum açılamadı. Erişim kodunu kontrol edin ({0}).",
        )
        into["Der Drucker hat die Datenverbindung abgelehnt ({0})."] = arrayOf(
            "The printer refused the data connection ({0}).",
            "Принтер отклонил соединение для данных ({0}).",
            "Yazıcı veri bağlantısını reddetti ({0}).",
        )
        into["Der Drucker hat den Upload abgelehnt ({0}). Ist eine SD-Karte eingelegt?"] = arrayOf(
            "The printer rejected the upload ({0}). Is an SD card inserted?",
            "Принтер отклонил загрузку ({0}). Вставлена ли SD-карта?",
            "Yazıcı yüklemeyi reddetti ({0}). SD kart takılı mı?",
        )
        into["Der Upload wurde nicht bestätigt ({0})."] = arrayOf(
            "The upload was not confirmed ({0}).",
            "Загрузка не подтверждена ({0}).",
            "Yükleme onaylanmadı ({0}).",
        )
        into["Der Drucker antwortet nicht mehr. Prüfe WLAN und „LAN Only“-Modus."] = arrayOf(
            "The printer no longer answers. Check Wi-Fi and “LAN Only” mode.",
            "Принтер больше не отвечает. Проверьте Wi-Fi и режим «LAN Only».",
            "Yazıcı artık yanıt vermiyor. Wi-Fi’ı ve “LAN Only” modunu kontrol edin.",
        )
        into["Der Drucker hat die Verbindung getrennt."] = arrayOf(
            "The printer closed the connection.",
            "Принтер разорвал соединение.",
            "Yazıcı bağlantıyı kesti.",
        )
        into["Unerwartete Antwort vom Drucker: {0}"] = arrayOf(
            "Unexpected answer from the printer: {0}",
            "Неожиданный ответ принтера: {0}",
            "Yazıcıdan beklenmeyen yanıt: {0}",
        )
        into["Unerwartete PASV-Antwort vom Drucker: {0}"] = arrayOf(
            "Unexpected PASV answer from the printer: {0}",
            "Неожиданный ответ PASV принтера: {0}",
            "Yazıcıdan beklenmeyen PASV yanıtı: {0}",
        )
        into["Drucker nicht erreichbar. Prüfe die IP-Adresse, ob Handy und Drucker im selben WLAN sind und ob am Drucker „LAN Only“ aktiv ist."] = arrayOf(
            "Printer not reachable. Check the IP address, whether phone and printer are in the same Wi-Fi and whether “LAN Only” is on.",
            "Принтер недоступен. Проверьте IP-адрес, общую сеть Wi-Fi и включён ли «LAN Only».",
            "Yazıcıya ulaşılamıyor. IP adresini, telefon ve yazıcının aynı Wi-Fi’da olduğunu ve “LAN Only” modunu kontrol edin.",
        )
        into["Die G-Code-Datei ist leer oder fehlt."] = arrayOf(
            "The G-code file is empty or missing.",
            "Файл G-кода пуст или отсутствует.",
            "G-code dosyası boş veya yok.",
        )
        into["Die G-Code-Datei konnte nicht vollständig gelesen werden."] = arrayOf(
            "The G-code file could not be read completely.",
            "Не удалось полностью прочитать файл G-кода.",
            "G-code dosyası tam okunamadı.",
        )
        into["Die Druckeradresse ist ungültig."] = arrayOf(
            "The printer address is invalid.",
            "Неверный адрес принтера.",
            "Yazıcı adresi geçersiz.",
        )
        into["Drucker unter {0} nicht gefunden. Ist er eingeschaltet, im selben WLAN wie das Handy und ist am Drucker „LAN Only“ an? Die IP steht am Drucker unter Einstellungen → Netzwerk."] = arrayOf(
            "Printer not found at {0}. Is it on, in the same Wi-Fi as the phone, and is “LAN Only” on? The IP is shown on the printer under Settings → Network.",
            "Принтер по адресу {0} не найден. Он включён, в той же сети Wi-Fi и включён ли «LAN Only»? IP указан на принтере: Настройки → Сеть.",
            "{0} adresinde yazıcı bulunamadı. Açık mı, telefonla aynı Wi-Fi’da mı ve “LAN Only” etkin mi? IP, yazıcıda Ayarlar → Ağ altındadır.",
        )
        into["Zugriff verweigert – Zugangscode im Druckerprofil prüfen"] = arrayOf(
            "access denied – check the access code in the printer profile",
            "доступ запрещён – проверьте код доступа в профиле принтера",
            "erişim reddedildi – yazıcı profilindeki erişim kodunu kontrol edin",
        )
        into["Speicherort am Drucker nicht gefunden"] = arrayOf(
            "storage location not found on the printer",
            "место хранения на принтере не найдено",
            "yazıcıda depolama yeri bulunamadı",
        )
        into["ungültige Anfrage"] = arrayOf(
            "invalid request",
            "неверный запрос",
            "geçersiz istek",
        )
        into["Datei konnte am Drucker nicht geschrieben werden – Speicher prüfen und Drucker neu starten"] = arrayOf(
            "the printer could not write the file – check its storage and restart it",
            "принтер не смог записать файл – проверьте память и перезапустите его",
            "yazıcı dosyayı yazamadı – depolamayı kontrol edip yeniden başlatın",
        )
        into["Drucker ist beschäftigt – laufenden Druck/Vorgang abwarten"] = arrayOf(
            "the printer is busy – wait for the current job",
            "принтер занят – дождитесь окончания задания",
            "yazıcı meşgul – süren işi bekleyin",
        )
        into["Prüfsumme stimmt nicht – Datei kam nicht vollständig an (WLAN gestört?)"] = arrayOf(
            "checksum mismatch – the file did not arrive completely (Wi-Fi problems?)",
            "контрольная сумма не совпала – файл дошёл не полностью (помехи Wi-Fi?)",
            "sağlama uyuşmuyor – dosya eksik ulaştı (Wi-Fi sorunu mu?)",
        )
        into["unbekannter Fehler"] = arrayOf(
            "unknown error",
            "неизвестная ошибка",
            "bilinmeyen hata",
        )
        into["Die Verbindung zum Drucker ist beim Senden abgebrochen. Prüfe das WLAN und versuche es erneut."] = arrayOf(
            "The connection to the printer broke while sending. Check the Wi-Fi and try again.",
            "Связь с принтером прервалась при отправке. Проверьте Wi-Fi и повторите.",
            "Gönderirken yazıcı bağlantısı koptu. Wi-Fi’ı kontrol edip yeniden deneyin.",
        )
        into["Der Drucker hat den Zugangscode abgelehnt. Trage den Code vom Druckerbildschirm im Druckerprofil als API-Schlüssel ein."] = arrayOf(
            "The printer rejected the access code. Enter the code from the printer’s screen as API key in the printer profile.",
            "Принтер отклонил код доступа. Введите код с экрана принтера в профиле как ключ API.",
            "Yazıcı erişim kodunu reddetti. Yazıcı ekranındaki kodu profile API anahtarı olarak girin.",
        )
        into["Der Drucker hat den Upload von {0} abgelehnt (HTTP {1}).{2}"] = arrayOf(
            "The printer rejected the upload of {0} (HTTP {1}).{2}",
            "Принтер отклонил загрузку {0} (HTTP {1}).{2}",
            "Yazıcı {0} yüklemesini reddetti (HTTP {1}).{2}",
        )
        into["Der Drucker hat den Upload von {0} abgelehnt: {1} (Code {2}).{3}"] = arrayOf(
            "The printer rejected the upload of {0}: {1} (code {2}).{3}",
            "Принтер отклонил загрузку {0}: {1} (код {2}).{3}",
            "Yazıcı {0} yüklemesini reddetti: {1} (kod {2}).{3}",
        )
        into["Der Drucker ist unter dieser Adresse nicht erreichbar. Prüfe die IP-Adresse im Druckerprofil und ob am Drucker „LAN Only“ eingeschaltet ist."] = arrayOf(
            "The printer is not reachable at this address. Check the IP address in the printer profile and whether “LAN Only” is on.",
            "По этому адресу принтер недоступен. Проверьте IP-адрес в профиле и включён ли «LAN Only».",
            "Yazıcıya bu adresten ulaşılamıyor. Profildeki IP adresini ve “LAN Only” modunu kontrol edin.",
        )
        into["Letzte Projekte"] = arrayOf(
            "Recent projects",
            "Недавние проекты",
            "Son projeler",
        )
        into["Noch keine Projekte gespeichert. Jede Bearbeitung wird ab jetzt automatisch gesichert."] = arrayOf(
            "No projects saved yet. From now on every edit is saved automatically.",
            "Проектов пока нет. Теперь каждое изменение сохраняется автоматически.",
            "Henüz kayıtlı proje yok. Bundan sonra her düzenleme otomatik kaydedilir.",
        )
        into["Löschen"] = arrayOf(
            "Delete",
            "Удалить",
            "Sil",
        )
        into["Schließen"] = arrayOf(
            "Close",
            "Закрыть",
            "Kapat",
        )
    }

    private fun part4(into: HashMap<String, Array<String>>) {
        into["\nSmart Slice passt {0} Einstellungen nachvollziehbar an."] = arrayOf(
            "\nSmart Slice adjusts {0} settings, all listed.",
            "\nSmart Slice меняет настроек: {0}, все показаны.",
            "\nSmart Slice {0} ayarı değiştirir, hepsi listelenir.",
        )
        into["Tree / nur Druckbett"] = arrayOf(
            "tree / build plate only",
            "дерево / только от стола",
            "ağaç / yalnızca tabla",
        )
        into["Support bleibt auf druckkritische Geometrie begrenzt."] = arrayOf(
            "Supports stay limited to geometry that needs them.",
            "Поддержки только там, где без них нельзя.",
            "Destek yalnızca gereken geometriyle sınırlı kalır.",
        )
        into["Geschwindigkeit"] = arrayOf(
            "Speed",
            "Скорость",
            "Hız",
        )
        into["Ausgewogen"] = arrayOf(
            "Balanced",
            "Сбалансированно",
            "Dengeli",
        )
        into["Schraubendurchmesser"] = arrayOf(
            "Screw diameter",
            "Диаметр винта",
            "Vida çapı",
        )
        into["Gewindesteigung"] = arrayOf(
            "Thread pitch",
            "Шаг резьбы",
            "Diş adımı",
        )
        into["Durchgangsloch"] = arrayOf(
            "Through hole",
            "Сквозное отверстие",
            "Geçme deliği",
        )
        into["Gewinde-Nenndurchmesser"] = arrayOf(
            "Nominal thread diameter",
            "Номинальный диаметр резьбы",
            "Anma diş çapı",
        )
        into["Radiales Gewindespiel"] = arrayOf(
            "Radial thread clearance",
            "Радиальный зазор резьбы",
            "Radyal diş boşluğu",
        )
        into["Scheibenloch"] = arrayOf(
            "Washer hole",
            "Отверстие шайбы",
            "Pul deliği",
        )
        into[" Antwort des Druckers: {0}"] = arrayOf(
            " Printer’s answer: {0}",
            " Ответ принтера: {0}",
            " Yazıcının yanıtı: {0}",
        )
        into[" Aktueller Status: {0}"] = arrayOf(
            " Current status: {0}",
            " Текущее состояние: {0}",
            " Geçerli durum: {0}",
        )
        into["Druckerfehler {0}"] = arrayOf(
            "Printer error {0}",
            "Ошибка принтера {0}",
            "Yazıcı hatası {0}",
        )
        into["Druckstart abgelehnt: {0}"] = arrayOf(
            "Print start rejected: {0}",
            "Запуск печати отклонён: {0}",
            "Baskı başlatma reddedildi: {0}",
        )
    }

    private fun part5(into: HashMap<String, Array<String>>) {
        into["Hier sind keine Druckdateien oder Modelle."] = arrayOf("There are no print files or models here.", "Здесь нет файлов печати или моделей.", "Burada baskı dosyası veya model yok.")
        into["Druckdateien und Modelle bitte getrennt auswählen, 3MF-Dateien einzeln."] = arrayOf("Please select print files and models separately, 3MF files one at a time.", "Выбирайте файлы печати и модели отдельно, файлы 3MF по одному.", "Baskı dosyalarını ve modelleri ayrı seçin, 3MF dosyalarını tek tek.")
        into["Auf die Druckplatte"] = arrayOf("Onto the build plate", "На печатную платформу", "Tablaya yerleştir")
        into["Gib zuerst einen Text ein."] = arrayOf("Enter a text first.", "Сначала введите текст.", "Önce bir metin girin.")
        into["Die Bemalung konnte nicht gespeichert werden. Das Modell ist unverändert."] = arrayOf("The paint could not be saved. The model is unchanged.", "Не удалось сохранить раскраску. Модель не изменена.", "Boyama kaydedilemedi. Model değişmedi.")
        into["Die variable Schichthöhe dieses Modells wurde zurückgesetzt. Wende sie bei Bedarf neu an."] = arrayOf("The variable layer height of this model was reset. Apply it again if you need it.", "Переменная высота слоя этой модели сброшена. При необходимости примените её снова.", "Bu modelin değişken katman yüksekliği sıfırlandı. Gerekirse yeniden uygulayın.")
        into["Stützen sind ausgeschaltet"] = arrayOf("Supports are switched off", "Поддержки выключены", "Destekler kapalı")
        into["Gemalte Stützen werden nur gedruckt, wenn Stützen eingeschaltet sind. Jetzt einschalten, nur für die bemalten Stellen? Das ändert dein Druckprofil."] = arrayOf("Painted supports are only printed while supports are switched on. Switch them on now, only for the painted areas? This changes your print profile.", "Нарисованные поддержки печатаются, только если поддержки включены. Включить их сейчас только для раскрашенных мест? Это изменит ваш профиль печати.", "Boyanan destekler yalnızca destekler açıkken basılır. Şimdi yalnızca boyanan yerler için açılsın mı? Bu, baskı profilinizi değiştirir.")
        into["Einschalten"] = arrayOf("Switch on", "Включить", "Aç")
        into["Der Schnitt hat nicht geklappt. Das Modell ist unverändert."] = arrayOf("The cut did not work. The model is unchanged.", "Разрез не удался. Модель не изменена.", "Kesim başarısız oldu. Model değişmedi.")
        into["Die Schnittebene trifft das Modell nicht."] = arrayOf("The cutting plane does not touch the model.", "Плоскость разреза не касается модели.", "Kesme düzlemi modele değmiyor.")
        into["Wolle"] = arrayOf("Wool", "Шерсть", "Yün")
        into["Strick"] = arrayOf("Knit", "Вязка", "Örgü")
        into["Leder"] = arrayOf("Leather", "Кожа", "Deri")
        into["Stein"] = arrayOf("Stone", "Камень", "Taş")
        into["Mosaik"] = arrayOf("Mosaic", "Мозаика", "Mozaik")
        into["Gehämmert"] = arrayOf("Hammered", "Чеканка", "Dövme")
        into["Rau"] = arrayOf("Rough", "Шероховатая", "Pürüzlü")
        into["Samt"] = arrayOf("Velvet", "Бархат", "Kadife")
        into["Ganzes Modell"] = arrayOf("Whole model", "Вся модель", "Tüm model")
        into["Überall entfernen"] = arrayOf("Remove everywhere", "Убрать везде", "Her yerden kaldır")
        into["Die Textur entsteht an den Seitenflächen, nicht oben und unten. Zu sehen ist sie nach dem Slicen. Alle bemalten Modelle bekommen dieselbe Art."] = arrayOf("The texture is made on the side faces, not on top and bottom. You see it after slicing. All painted models get the same kind.", "Текстура создаётся на боковых поверхностях, не сверху и не снизу. Она видна после нарезки. Все раскрашенные модели получают один и тот же вид.", "Doku yan yüzeylerde oluşur, üstte ve altta değil. Dilimlemeden sonra görünür. Boyanan tüm modeller aynı türü alır.")
        into["Als Liste anzeigen"] = arrayOf("Show as list", "Показать списком", "Liste olarak göster")
        into["Große Vorschaubilder anzeigen"] = arrayOf("Show large previews", "Показать крупные миниатюры", "Büyük önizlemeleri göster")
        into["Hersteller wählen"] = arrayOf("Choose the manufacturer", "Выберите производителя", "Üretici seçin")
        into["Suchen oder eigene Marke eingeben"] = arrayOf("Search or enter your own brand", "Найдите или введите свою марку", "Arayın veya kendi markanızı girin")
        into["Temperaturen vom Hersteller, Lüfter und Fluss von deinem Drucker."] = arrayOf("Temperatures from the manufacturer, fans and flow from your printer.", "Температуры от производителя, обдув и поток от вашего принтера.", "Sıcaklıklar üreticiden, fan ve akış yazıcınızdan.")
        into["Diese Marke steht nicht in der Liste. Die Temperaturen sind übliche Werte, vergleiche sie mit der Rolle."] = arrayOf("This brand is not in the list. The temperatures are common values, compare them with the spool.", "Этой марки нет в списке. Температуры — обычные значения, сверьте их с катушкой.", "Bu marka listede yok. Sıcaklıklar genel değerlerdir, makarayla karşılaştırın.")
        into["Eigene Marke: {0}"] = arrayOf("Own brand: {0}", "Своя марка: {0}", "Kendi markam: {0}")
        into["{0} Filamente"] = arrayOf("{0} filaments", "Филаментов: {0}", "{0} filament")
        into["{0} · Düse {1} °C · Bett {2} °C"] = arrayOf("{0} · Nozzle {1} °C · Bed {2} °C", "{0} · Сопло {1} °C · Стол {2} °C", "{0} · Nozul {1} °C · Tabla {2} °C")
        into["Anderer Hersteller"] = arrayOf("Other manufacturer", "Другой производитель", "Başka üretici")
        into["Hersteller: {0}"] = arrayOf("Manufacturer: {0}", "Производитель: {0}", "Üretici: {0}")
        into["Ändern"] = arrayOf("Change", "Изменить", "Değiştir")
        into["Filament eines anderen Herstellers hinzufügen"] = arrayOf("Add a filament of another manufacturer", "Добавить филамент другого производителя", "Başka üreticinin filamentini ekle")
        into["Hinzugefügt"] = arrayOf("Added", "Добавлено", "Eklenenler")
        into["Interne Versionsnummer {0} von CADslicebuilder."] = arrayOf(
            "Internal version number {0} of CADslicebuilder.",
            "Внутренний номер версии CADslicebuilder: {0}.",
            "CADslicebuilder iç sürüm numarası {0}.",
        )
        into["Für andere Drucker"] = arrayOf("For other printers", "Для других принтеров", "Diğer yazıcılar için")
        into["Danke, dass du dabei bist!"] = arrayOf(
            "Thank you for being part of it!",
            "Спасибо, что вы с нами!",
            "Bizimle olduğunuz için teşekkürler!",
        )
        into["Dieses Profil gibt es mehrfach. Die Zeile compatible_printers fehlt."] = arrayOf(
            "There are several profiles with this name. The line compatible_printers is missing.",
            "Профилей с таким именем несколько. Не хватает строки compatible_printers.",
            "Bu adda birden fazla profil var. compatible_printers satırı eksik.",
        )
        into["Werte für {0} merken"] = arrayOf(
            "Remember values for {0}",
            "Запомнить значения для {0}",
            "{0} için değerleri hatırla",
        )
        into["Druckdatei prüfen"] = arrayOf(
            "Check the print file",
            "Проверьте файл печати",
            "Baskı dosyasını kontrol edin",
        )
        into["Diese Werte in der fertigen Datei weichen von deinen Einstellungen ab:"] = arrayOf(
            "These values in the finished file differ from your settings:",
            "Эти значения в готовом файле отличаются от настроек:",
            "Bitmiş dosyadaki bu değerler ayarlarınızdan farklı:",
        )
        into["Düse T{0}: {1} °C → {2} °C"] = arrayOf(
            "Nozzle T{0}: {1} °C → {2} °C",
            "Сопло T{0}: {1} °C → {2} °C",
            "Nozul T{0}: {1} °C → {2} °C",
        )
        into["Die gewünschte Schichthöhe von {0} mm passt nicht zur Düse, deshalb {1} mm."] = arrayOf(
            "The requested layer height of {0} mm does not suit the nozzle, so {1} mm is used.",
            "Высота слоя {0} мм не подходит к соплу, поэтому {1} мм.",
            "İstenen {0} mm katman yüksekliği nozula uymuyor, bu yüzden {1} mm.",
        )
        into["Der Vasenmodus geht nur mit einem Objekt auf der Platte."] = arrayOf(
            "Vase mode only works with one object on the plate.",
            "Режим вазы работает только с одним объектом на столе.",
            "Vazo modu yalnızca tablada tek nesneyle çalışır.",
        )
        into["Überhänge erkennt Smart-Experte nicht. Hat dein Teil welche, slice mit „Slicen“ und schalte dort Stützen ein."] = arrayOf(
            "Smart Expert does not detect overhangs. If your part has any, use “Slice” and turn supports on there.",
            "Smart Expert не распознаёт нависания. Если они есть, используйте «Нарезать» и включите поддержки.",
            "Smart Expert çıkıntıları algılamaz. Parçanızda varsa “Dilimle” ile dilimleyip desteği açın.",
        )
        into["Dein eingestellter Brim bleibt unverändert."] = arrayOf(
            "Your own brim setting stays unchanged.",
            "Ваша настройка каймы не меняется.",
            "Kendi kenarlık ayarınız değişmez.",
        )
        into["{0} verzieht sich leicht, deshalb ist der automatische Brim an."] = arrayOf(
            "{0} warps easily, so the automatic brim is on.",
            "{0} легко коробится, поэтому включена автоматическая кайма.",
            "{0} kolay çarpılır, bu yüzden otomatik kenarlık açık.",
        )
        into["Stützstil"] = arrayOf(
            "Support style",
            "Стиль поддержек",
            "Destek stili",
        )
        into["Aktiver Drucker"] = arrayOf(
            "Active printer",
            "Активный принтер",
            "Etkin yazıcı",
        )
        into["Aktives Druckprofil"] = arrayOf(
            "Active print profile",
            "Активный профиль печати",
            "Etkin baskı profili",
        )
        into["Akzentfarbe"] = arrayOf(
            "Accent color",
            "Цвет акцента",
            "Vurgu rengi",
        )
        into["Alle Einstellungen exportieren"] = arrayOf(
            "Export all settings",
            "Экспортировать все настройки",
            "Tüm ayarları dışa aktar",
        )
        into["Als neues Profil speichern"] = arrayOf(
            "Save as new profile",
            "Сохранить как новый профиль",
            "Yeni profil olarak kaydet",
        )
        into["Das Modell hat mehrere Farben. Die Slots ordnest du im nächsten Schritt zu."] = arrayOf(
            "The model has several colors. You assign the slots in the next step.",
            "В модели несколько цветов. Слоты назначаются на следующем шаге.",
            "Modelde birden çok renk var. Yuvaları sonraki adımda atarsınız.",
        )
        into["Das hat nicht geklappt. Deine Einstellungen sind unverändert."] = arrayOf(
            "That did not work. Your settings are unchanged.",
            "Не получилось. Настройки не изменены.",
            "Olmadı. Ayarlarınız değişmedi.",
        )
        into["Das ist keine gültige Zahl."] = arrayOf(
            "This is not a valid number.",
            "Это недопустимое число.",
            "Bu geçerli bir sayı değil.",
        )
        into["Der Drucker meldet kein eingelegtes Filament."] = arrayOf(
            "The printer reports no loaded filament.",
            "Принтер не сообщает о загруженном филаменте.",
            "Yazıcı takılı filament bildirmiyor.",
        )
        into["Der Stand vor dem Import ist wieder da."] = arrayOf(
            "Everything is back to how it was before the import.",
            "Восстановлено состояние до импорта.",
            "İçe aktarmadan önceki durum geri geldi.",
        )
        into["Der Wert liegt außerhalb des erlaubten Bereichs."] = arrayOf(
            "The value is outside the allowed range.",
            "Значение вне допустимого диапазона.",
            "Değer izin verilen aralığın dışında.",
        )
        into["Design"] = arrayOf(
            "Theme",
            "Оформление",
            "Tema",
        )
        into["Die Datei enthält keine Änderungen."] = arrayOf(
            "The file contains no changes.",
            "В файле нет изменений.",
            "Dosyada değişiklik yok.",
        )
        into["Die Datei konnte nicht gelesen werden."] = arrayOf(
            "The file could not be read.",
            "Не удалось прочитать файл.",
            "Dosya okunamadı.",
        )
        into["Diese Einstellung kennt die App nicht."] = arrayOf(
            "The app does not know this setting.",
            "Приложение не знает эту настройку.",
            "Uygulama bu ayarı tanımıyor.",
        )
        into["Diese Einstellungen übernehmen?"] = arrayOf(
            "Apply these settings?",
            "Применить эти настройки?",
            "Bu ayarlar uygulansın mı?",
        )
        into["Diesen Abschnitt kennt die App nicht."] = arrayOf(
            "The app does not know this section.",
            "Приложение не знает этот раздел.",
            "Uygulama bu bölümü tanımıyor.",
        )
        into["Diesen Wert gibt es hier nicht."] = arrayOf(
            "This value does not exist here.",
            "Такого значения здесь нет.",
            "Burada böyle bir değer yok.",
        )
        into["Dieses Profil gibt es in der App nicht."] = arrayOf(
            "The app does not have this profile.",
            "В приложении нет этого профиля.",
            "Uygulamada bu profil yok.",
        )
        into["Düse {0} °C · Bett {1} °C"] = arrayOf(
            "Nozzle {0} °C · Bed {1} °C",
            "Сопло {0} °C · Стол {1} °C",
            "Nozul {0} °C · Tabla {1} °C",
        )
        into["Ein Wert fehlt oder ist keine gültige Zahl."] = arrayOf(
            "A value is missing or not a valid number.",
            "Значение отсутствует или не является числом.",
            "Bir değer eksik veya geçerli bir sayı değil.",
        )
        into["Eine Textdatei mit allen Werten, ohne Zugangscode"] = arrayOf(
            "One text file with all values, without the access code",
            "Текстовый файл со всеми значениями, без кода доступа",
            "Tüm değerleri içeren metin dosyası, erişim kodu olmadan",
        )
        into["Eingelegte Druckplatte"] = arrayOf(
            "Build plate in the printer",
            "Установленная пластина",
            "Yazıcıdaki baskı plakası",
        )
        into["Einstellungen gespeichert."] = arrayOf(
            "Settings saved.",
            "Настройки сохранены.",
            "Ayarlar kaydedildi.",
        )
        into["Einstellungen importieren"] = arrayOf(
            "Import settings",
            "Импортировать настройки",
            "Ayarları içe aktar",
        )
        into["Einstellungen sichern"] = arrayOf(
            "Back up settings",
            "Резервная копия настроек",
            "Ayarları yedekle",
        )
        into["Einzelne Profile exportieren (.ini)"] = arrayOf(
            "Export single profiles (.ini)",
            "Экспорт отдельных профилей (.ini)",
            "Tek profilleri dışa aktar (.ini)",
        )
        into["Enthält auch den Zugangscode, wenn du einen Drucker auswählst"] = arrayOf(
            "Includes the access code if you pick a printer",
            "Содержит код доступа, если выбран принтер",
            "Yazıcı seçerseniz erişim kodunu da içerir",
        )
        into["Filamentplätze"] = arrayOf(
            "Filament slots",
            "Слоты филамента",
            "Filament yuvaları",
        )
        into["Für diese Platte steht im Filament 0 °C. Das Bett bleibt kalt."] = arrayOf(
            "The filament has 0 °C for this plate. The bed stays cold.",
            "Для этой пластины в филаменте указано 0 °C. Стол останется холодным.",
            "Filamentte bu plaka için 0 °C yazıyor. Tabla soğuk kalır.",
        )
        into["Größe gleichmäßig ändern"] = arrayOf(
            "Scale evenly",
            "Равномерное масштабирование",
            "Orantılı ölçekle",
        )
        into["Größe in mm statt Prozent"] = arrayOf(
            "Size in mm instead of percent",
            "Размер в мм вместо процентов",
            "Yüzde yerine mm olarak boyut",
        )
        into["Kamera ohne Perspektive"] = arrayOf(
            "Camera without perspective",
            "Камера без перспективы",
            "Perspektifsiz kamera",
        )
        into["Kamerasteuerung"] = arrayOf(
            "Camera control",
            "Управление камерой",
            "Kamera denetimi",
        )
        into["Leistungsmodus"] = arrayOf(
            "Performance mode",
            "Режим производительности",
            "Performans modu",
        )
        into["Letzten Import rückgängig machen"] = arrayOf(
            "Undo the last import",
            "Отменить последний импорт",
            "Son içe aktarmayı geri al",
        )
        into["Meldung, wenn der Druck fertig ist"] = arrayOf(
            "Message when the print is finished",
            "Уведомление о завершении печати",
            "Baskı bitince bildirim",
        )
        into["Menüleiste ausgeklappt"] = arrayOf(
            "Menu bar unfolded",
            "Панель меню развёрнута",
            "Menü çubuğu açık",
        )
        into["Menüleiste ausklappen"] = arrayOf(
            "Unfold the menu bar",
            "Развернуть панель меню",
            "Menü çubuğunu aç",
        )
        into["Menüleiste einklappen"] = arrayOf(
            "Fold the menu bar",
            "Свернуть панель меню",
            "Menü çubuğunu kapat",
        )
        into["Möglich ist: {0}"] = arrayOf(
            "Possible: {0}",
            "Возможно: {0}",
            "Olası: {0}",
        )
        into["Neue Druckplatte, es wird neu gesliced …"] = arrayOf(
            "New build plate, slicing again …",
            "Новая пластина, нарезка заново …",
            "Yeni plaka, yeniden dilimleniyor …",
        )
        into["Neues Profil"] = arrayOf(
            "New profile",
            "Новый профиль",
            "Yeni profil",
        )
        into["Speichern fehlgeschlagen: {0}"] = arrayOf(
            "Saving failed: {0}",
            "Не удалось сохранить: {0}",
            "Kaydedilemedi: {0}",
        )
        into["Sprache"] = arrayOf(
            "Language",
            "Язык",
            "Dil",
        )
        into["Standard"] = arrayOf(
            "default",
            "по умолчанию",
            "varsayılan",
        )
        into["Textgröße in Prozent"] = arrayOf(
            "Text size in percent",
            "Размер текста в процентах",
            "Yüzde olarak yazı boyutu",
        )
        into["Umbenennen und speichern"] = arrayOf(
            "Rename and save",
            "Переименовать и сохранить",
            "Yeniden adlandır ve kaydet",
        )
        into["Werte rechts vom = ändern, dann in der App einlesen: App > Einstellungen sichern > Importieren."] = arrayOf(
            "Change the values to the right of the = and read the file in the app: App > Back up settings > Import.",
            "Измените значения справа от = и загрузите файл: Приложение > Резервная копия настроек > Импорт.",
            "= işaretinin sağındaki değerleri değiştirin, sonra uygulamada açın: Uygulama > Ayarları yedekle > İçe aktar.",
        )
        into["Zeigt vorher, was sich ändert. Nimmt auch .ini-Profile."] = arrayOf(
            "Shows first what will change. Also takes .ini profiles.",
            "Сначала показывает изменения. Принимает и профили .ini.",
            "Önce neyin değişeceğini gösterir. .ini profillerini de alır.",
        )
        into["Zeile {0} der Datei ist nicht lesbar."] = arrayOf(
            "Line {0} of the file cannot be read.",
            "Строку {0} файла не удалось прочитать.",
            "Dosyanın {0}. satırı okunamıyor.",
        )
        into["Zeilen mit # sind nur Erklärung. Zugangscode und Schlüssel stehen absichtlich nicht in dieser Datei."] = arrayOf(
            "Lines with # only explain. The access code and keys are left out of this file on purpose.",
            "Строки с # — только пояснения. Код доступа и ключи намеренно не включены в файл.",
            "# ile başlayan satırlar yalnızca açıklamadır. Erişim kodu ve anahtarlar bilerek dosyada yoktur.",
        )
        into["Zeitraffer aufnehmen"] = arrayOf(
            "Record a time-lapse",
            "Записывать таймлапс",
            "Hızlandırılmış video kaydet",
        )
        into["eigener Wert"] = arrayOf(
            "own value",
            "своё значение",
            "kendi değeriniz",
        )
        into["geändert"] = arrayOf(
            "changed",
            "изменено",
            "değiştirildi",
        )
        into["geändert, Standard: {0}"] = arrayOf(
            "changed, default: {0}",
            "изменено, по умолчанию: {0}",
            "değiştirildi, varsayılan: {0}",
        )
        into["möglich: {0}"] = arrayOf(
            "possible: {0}",
            "возможно: {0}",
            "olası: {0}",
        )
        into["{0} · Bett {1} °C"] = arrayOf(
            "{0} · Bed {1} °C",
            "{0} · Стол {1} °C",
            "{0} · Tabla {1} °C",
        )
        into["{0} Änderungen übernommen."] = arrayOf(
            "{0} changes applied.",
            "Применено изменений: {0}.",
            "{0} değişiklik uygulandı.",
        )
        into["{0} übernehmen"] = arrayOf(
            "Apply {0}",
            "Применить: {0}",
            "{0} uygula",
        )
        into["Material | Farbe | Filamentprofil"] = arrayOf(
            "Material | color | filament profile",
            "Материал | цвет | профиль филамента",
            "Malzeme | renk | filament profili",
        )
        into["Aufbau: Material | #RRGGBB | vorhandenes Filamentprofil"] = arrayOf(
            "Format: material | #RRGGBB | existing filament profile",
            "Формат: материал | #RRGGBB | существующий профиль филамента",
            "Biçim: malzeme | #RRGGBB | var olan filament profili",
        )
    }

    /** The five steps of the workspace and the model websites. */
    private fun part6(into: HashMap<String, Array<String>>) {
        into["Seite zurück"] = arrayOf("Page back", "Страница назад", "Önceki sayfa")
        into["Modell wird geladen … {0} %"] = arrayOf("Loading model … {0} %", "Загрузка модели … {0} %", "Model yükleniyor … %{0}")
        into["Modell wird geladen …"] = arrayOf("Loading model …", "Загрузка модели …", "Model yükleniyor …")
        into["Abbrechen"] = arrayOf("Cancel", "Отмена", "İptal")
        into["Im Browser öffnen"] = arrayOf("Open in browser", "Открыть в браузере", "Tarayıcıda aç")
        into["Auf diesem Gerät ist kein Browser verfügbar."] = arrayOf("No browser is available on this device.", "На этом устройстве нет браузера.", "Bu cihazda tarayıcı yok.")
        into["Diese Datei gibt die Seite nur an einen Browser heraus. Öffne sie im Browser und lade sie danach unter „Dateien“."] = arrayOf("The site only gives this file to a browser. Open it in the browser, then load it under “Files”.", "Сайт отдаёт этот файл только браузеру. Откройте его в браузере, затем загрузите в разделе «Файлы».", "Site bu dosyayı yalnızca tarayıcıya veriyor. Tarayıcıda açın, sonra “Dosyalar” altından yükleyin.")
        into["„{0}“ ist kein Modell, das die App laden kann."] = arrayOf("“{0}” is not a model the app can load.", "«{0}» — не модель, которую может загрузить приложение.", "“{0}” uygulamanın yükleyebileceği bir model değil.")
        into["Herunterladen fehlgeschlagen: {0}"] = arrayOf("Download failed: {0}", "Не удалось скачать: {0}", "İndirme başarısız: {0}")
        into["Filament wählen"] = arrayOf("Choose filament", "Выберите филамент", "Filament seç")
        into["Lese …"] = arrayOf("Reading …", "Чтение …", "Okunuyor …")
        into["Vom Drucker"] = arrayOf("From printer", "С принтера", "Yazıcıdan")
        into["Farben und Objekte einzeln zuordnen"] = arrayOf("Assign colors and objects one by one", "Назначить цвета и объекты по отдельности", "Renkleri ve nesneleri tek tek ata")
        into["Weiteren Slot anlegen"] = arrayOf("Add another slot", "Добавить слот", "Yeni yuva ekle")
        into["Lade zuerst ein Modell."] = arrayOf("Load a model first.", "Сначала загрузите модель.", "Önce bir model yükleyin.")
        into["leer"] = arrayOf("empty", "пусто", "boş")
        into["Werte von T{0} bearbeiten"] = arrayOf("Edit values of T{0}", "Изменить значения T{0}", "T{0} değerlerini düzenle")
        into["Platzieren"] = arrayOf("Place", "Размещение", "Yerleştir")
        into["Verschieben"] = arrayOf("Move", "Переместить", "Taşı")
        into["Drehen"] = arrayOf("Rotate", "Повернуть", "Döndür")
        into["Skalieren"] = arrayOf("Scale", "Масштаб", "Ölçekle")
        into["Auf Fläche legen"] = arrayOf("Lay on face", "Положить гранью", "Yüzeye yatır")
        into["Beste Lage"] = arrayOf("Best position", "Лучшее положение", "En iyi konum")
        into["Zentrieren"] = arrayOf("Center", "По центру", "Ortala")
        into["Auf Platte ablegen"] = arrayOf("Drop to plate", "Опустить на стол", "Tablaya indir")
        into["Alle anordnen"] = arrayOf("Arrange all", "Разместить все", "Tümünü diz")
        into["Auf ein Objekt"] = arrayOf("Onto an object", "На объект", "Nesnenin üstüne")
        into["An eine Fläche"] = arrayOf("Onto a face", "К грани", "Bir yüzeye")
        into["Ausrichten"] = arrayOf("Align", "Выровнять", "Hizala")
        into["Verteilen"] = arrayOf("Distribute", "Распределить", "Dağıt")
        into["Platte füllen"] = arrayOf("Fill plate", "Заполнить стол", "Tablayı doldur")
        into["Drehung zurück"] = arrayOf("Reset rotation", "Сброс поворота", "Dönüşü sıfırla")
        into["Größe zurück"] = arrayOf("Reset size", "Сброс размера", "Boyutu sıfırla")
        into["Formen"] = arrayOf("Shape", "Форма", "Biçimlendir")
        into["Schneiden"] = arrayOf("Cut", "Разрезать", "Kes")
        into["Bohrung"] = arrayOf("Drill", "Отверстие", "Delik")
        into["Boolesch"] = arrayOf("Boolean", "Булева", "Boole")
        into["Beschriften"] = arrayOf("Label", "Надпись", "Yazı ekle")
        into["Vereinfachen"] = arrayOf("Simplify", "Упростить", "Basitleştir")
        into["Trennen"] = arrayOf("Split", "Разделить", "Ayır")
        into["Verbinden"] = arrayOf("Combine", "Соединить", "Birleştir")
        into["Massiv machen"] = arrayOf("Make solid", "Сделать сплошным", "Dolu yap")
        into["Bemalen"] = arrayOf("Paint", "Раскраска", "Boya")
        into["Farbe"] = arrayOf("Color", "Цвет", "Renk")
        into["Textur"] = arrayOf("Texture", "Текстура", "Doku")
        into["Naht"] = arrayOf("Seam", "Шов", "Dikiş")
        into["Objekte"] = arrayOf("Objects", "Объекты", "Nesneler")
        into["Objektliste"] = arrayOf("Object list", "Список объектов", "Nesne listesi")
        into["Alle wählen"] = arrayOf("Select all", "Выбрать все", "Tümünü seç")
        into["Duplizieren"] = arrayOf("Duplicate", "Дублировать", "Çoğalt")
        into["Andere Platte"] = arrayOf("Other plate", "Другой стол", "Başka tabla")
        into["Alle löschen"] = arrayOf("Delete all", "Удалить все", "Tümünü sil")
        into["Messen"] = arrayOf("Measure", "Измерить", "Ölç")
        into["Cadi fragen"] = arrayOf("Ask Cadi", "Спросить Cadi", "Cadi'ye sor")
        into["Alles bereit?"] = arrayOf("All set?", "Всё готово?", "Her şey hazır mı?")
        into["Noch nicht geslict"] = arrayOf("Not sliced yet", "Ещё не нарезано", "Henüz dilimlenmedi")
        into["Zum Slicen"] = arrayOf("Go to slicing", "К нарезке", "Dilimlemeye git")
        into["Senden und drucken"] = arrayOf("Send and print", "Отправить и печатать", "Gönder ve yazdır")
        into["Nur senden"] = arrayOf("Send only", "Только отправить", "Yalnızca gönder")
        into["Für diesen Drucker ist keine Adresse eingetragen. Du kannst die Druckdatei speichern oder die Adresse unter „Drucker“ nachtragen."] = arrayOf("This printer has no address yet. You can save the print file or add the address under “Printer”.", "У этого принтера не указан адрес. Можно сохранить файл печати или добавить адрес в разделе «Принтер».", "Bu yazıcının adresi girilmemiş. Baskı dosyasını kaydedebilir veya adresi “Yazıcı” altında ekleyebilirsiniz.")
        into["Als Datei"] = arrayOf("As file", "В файл", "Dosya olarak")
        into["Teilen"] = arrayOf("Share", "Поделиться", "Paylaş")
        into["Druckerfenster"] = arrayOf("Printer window", "Окно принтера", "Yazıcı penceresi")
        into["Verbunden. Fortschritt, Kamera, Temperaturen"] = arrayOf("Connected. Progress, camera, temperatures", "Подключено. Ход печати, камера, температуры", "Bağlı. İlerleme, kamera, sıcaklıklar")
        into["Verbinde …"] = arrayOf("Connecting …", "Подключение …", "Bağlanıyor …")
        into["Webseite des Druckers"] = arrayOf("Printer web page", "Веб-страница принтера", "Yazıcının web sayfası")
        into["Drucker einrichten"] = arrayOf("Set up printer", "Настроить принтер", "Yazıcıyı ayarla")
        into["Woher kommt das Modell?"] = arrayOf("Where does the model come from?", "Откуда взять модель?", "Model nereden gelsin?")
        into["Dateien"] = arrayOf("Files", "Файлы", "Dosyalar")
        into["Laden, sichern, letzte Projekte"] = arrayOf("Load, save, recent projects", "Загрузка, сохранение, недавние проекты", "Yükle, kaydet, son projeler")
        into["Online suchen"] = arrayOf("Search online", "Искать в сети", "Çevrimiçi ara")
        into["MakerWorld und mehr"] = arrayOf("MakerWorld and more", "MakerWorld и другие", "MakerWorld ve diğerleri")
        into["Selbst erstellen"] = arrayOf("Create your own", "Создать самому", "Kendin oluştur")
        into["Formen, Text, Schrauben"] = arrayOf("Shapes, text, screws", "Фигуры, текст, винты", "Şekiller, yazı, vidalar")
        into["Aus einem Bild"] = arrayOf("From a picture", "Из картинки", "Bir resimden")
        into["Lithophanie, KromaCut"] = arrayOf("Lithophane, KromaCut", "Литофания, KromaCut", "Litofan, KromaCut")
        into["Modell laden"] = arrayOf("Load model", "Загрузить модель", "Model yükle")
        into["Handy und Drucker"] = arrayOf("Phone and printer", "Телефон и принтер", "Telefon ve yazıcı")
        into["Als 3MF sichern"] = arrayOf("Save as 3MF", "Сохранить как 3MF", "3MF olarak kaydet")
        into["Grundkörper"] = arrayOf("Basic shape", "Базовая фигура", "Temel şekil")
        into["3D-Text"] = arrayOf("3D text", "3D-текст", "3B yazı")
        into["Schrauben"] = arrayOf("Screws", "Винты", "Vidalar")
        into["Schild, Anhänger"] = arrayOf("Tag, keychain", "Бирка, брелок", "Etiket, anahtarlık")
        into["Box mit Deckel"] = arrayOf("Box with lid", "Коробка с крышкой", "Kapaklı kutu")
        into["Kabelclip"] = arrayOf("Cable clip", "Клипса для кабеля", "Kablo klipsi")
        into["Kabelloch"] = arrayOf("Cable grommet", "Кабельный ввод", "Kablo geçişi")
        into["Wandhalter"] = arrayOf("Wall holder", "Настенный держатель", "Duvar askısı")
        into["Blumentopf"] = arrayOf("Flower pot", "Цветочный горшок", "Saksı")
        into["Pflanzschild"] = arrayOf("Plant label", "Табличка для растений", "Bitki etiketi")
        into["Handyständer"] = arrayOf("Phone stand", "Подставка для телефона", "Telefon standı")
        into["Steckerleiste"] = arrayOf("Power strip", "Удлинитель", "Priz tutucu")
        into["Bild in 3D"] = arrayOf("Picture to 3D", "Картинка в 3D", "Resmi 3B yap")
        into["Lithophanie"] = arrayOf("Lithophane", "Литофания", "Litofan")
        into["Modell aus Foto"] = arrayOf("Model from photo", "Модель по фото", "Fotoğraftan model")
        into["Bereit zum Slicen?"] = arrayOf("Ready to slice?", "Готовы к нарезке?", "Dilimlemeye hazır mı?")
        into["Druckeinstellungen"] = arrayOf("Print settings", "Настройки печати", "Baskı ayarları")
        into["Füllung, Wände, Stützen und mehr"] = arrayOf("Infill, walls, supports and more", "Заполнение, стенки, поддержки и другое", "Dolgu, duvarlar, destekler ve daha fazlası")
        into["Smart-Experte"] = arrayOf("Smart expert", "Умный эксперт", "Akıllı uzman")
        into["Kalibrieren"] = arrayOf("Calibrate", "Калибровка", "Kalibre et")
        into["Slicen"] = arrayOf("Slice", "Нарезать", "Dilimle")
        into["Slicen abgeschlossen"] = arrayOf("Slicing finished", "Нарезка завершена", "Dilimleme tamamlandı")
        into["Druckzeit"] = arrayOf("Print time", "Время печати", "Baskı süresi")
        into["Filament"] = arrayOf("Filament", "Филамент", "Filament")
        into["Schichten"] = arrayOf("Layers", "Слои", "Katmanlar")
        into["Druckinfo"] = arrayOf("Print info", "Сведения о печати", "Baskı bilgisi")
        into["Einfache Ansicht"] = arrayOf("Simple view", "Простой вид", "Basit görünüm")
        into["Weiter zum Drucken"] = arrayOf("Continue to printing", "Перейти к печати", "Yazdırmaya geç")
        into["Zurück"] = arrayOf("Back", "Назад", "Geri")
        into["Menü"] = arrayOf("Menu", "Меню", "Menü")
        into["Drucker"] = arrayOf("Printer", "Принтер", "Yazıcı")
        into["App"] = arrayOf("App", "Приложение", "Uygulama")
        into["Rückgängig"] = arrayOf("Undo", "Отменить", "Geri al")
        into["Wiederholen"] = arrayOf("Redo", "Повторить", "Yinele")
        into["Suche die beste Lage …"] = arrayOf("Looking for the best position …", "Поиск лучшего положения …", "En iyi konum aranıyor …")
        into["Beste Lage gefunden."] = arrayOf("Best position found.", "Лучшее положение найдено.", "En iyi konum bulundu.")
        into["Beste Lage gefunden. Sie braucht Stützen, die sind gerade ausgeschaltet."] = arrayOf("Best position found. It needs supports, which are switched off right now.", "Лучшее положение найдено. Нужны поддержки, сейчас они выключены.", "En iyi konum bulundu. Destek gerekiyor, şu anda kapalı.")
        into["Das Modell ist in jeder Lage zu groß für den Druckraum."] = arrayOf("The model is too large for the printer in any position.", "Модель слишком велика для принтера в любом положении.", "Model her konumda yazıcı için çok büyük.")
        into["{0} von {1} Modellen sind in jeder Lage zu groß für den Druckraum."] = arrayOf("{0} of {1} models are too large for the printer in any position.", "{0} из {1} моделей слишком велики для принтера в любом положении.", "{1} modelden {0} tanesi her konumda yazıcı için çok büyük.")
        into["Das Modell steht auf der Platte, ließ sich aber nicht drehen."] = arrayOf("The model stands on the plate but could not be turned.", "Модель стоит на столе, но повернуть её не удалось.", "Model tablada duruyor ama döndürülemedi.")
    }
}
