#!/usr/bin/env python3
import sys, os

res = sys.argv[1]

EN = '''
	<string name="import_archive">Import game data</string>
	<string name="import_archive_message">Pick a zip (with a valve/ folder inside), an APK from another port, or a NSIS .exe installer. Game data will be unpacked into the game data folder.</string>
	<string name="importing_archive">Importing game data</string>
	<string name="import_archive_done_title">Game data imported</string>
	<string name="import_archive_done_message">Unpacked to:\n%1$s</string>
	<string name="vr_controls">VR &amp; Controls</string>
	<string name="download_half_life">Download Half-Life</string>
	<string name="download_half_life_message">Half-Life itself is not included — use your own copy from Steam. Or download Valve\\'s free demos, they will be unpacked into the game data folder as the \\"valve\\" folder:</string>
	<string name="downloading_half_life">Downloading Half-Life</string>
	<string name="download_half_life_done_title">Half-Life downloaded</string>
	<string name="download_half_life_done_message">%1$s unpacked to:\\n%2$s\\n\\nSelect it in the game list and launch. For the full game, copy your valve folder from Steam to the same place.</string>
	<string name="import_detected_goldsrc">Detected GoldSrc engine (liblist.gam)</string>
	<string name="import_detected_source">Detected Source engine (gameinfo.txt)</string>
	<string name="import_detected_unknown">Unknown engine type</string>
'''

RU = '''
	<string name="import_archive">Импорт данных игры</string>
	<string name="import_archive_message">Выбери zip-архив (внутри должна быть папка valve), APK другого порта или NSIS-установщик .exe. Данные игры распакуются в папку данных игры.</string>
	<string name="importing_archive">Импорт данных игры</string>
	<string name="import_archive_done_title">Данные игры импортированы</string>
	<string name="import_archive_done_message">Распаковано в:\n%1$s</string>
	<string name="vr_controls">VR и управление</string>
	<string name="download_half_life">Скачать Half-Life</string>
	<string name="download_half_life_message">Сама Half-Life не входит в приложение — нужна своя копия из Steam. Можно бесплатно скачать официальные демо-версии Valve, они распакуются в папку данных игры как папка \\"valve\\":</string>
	<string name="downloading_half_life">Загрузка Half-Life</string>
	<string name="download_half_life_done_title">Half-Life скачан</string>
	<string name="download_half_life_done_message">%1$s распакован в:\\n%2$s\\n\\nВыбери игру в списке и запусти. Для полной версии скопируй свою папку valve из Steam туда же.</string>
	<string name="import_detected_goldsrc">Обнаружен движок GoldSrc (liblist.gam)</string>
	<string name="import_detected_source">Обнаружен движок Source (gameinfo.txt)</string>
	<string name="import_detected_unknown">Неизвестный тип движка</string>
'''

for rel, block in ((('values', 'strings.xml'), EN), (('values-ru', 'strings.xml'), RU)):
    path = os.path.join(res, rel[0], rel[1])
    text = open(path, encoding='utf-8').read()
    if 'download_half_life' in text:
        continue
    idx = text.rfind('</resources>')
    text = text[:idx] + block + text[idx:]
    open(path, 'w', encoding='utf-8').write(text)
    print('patched', path)
