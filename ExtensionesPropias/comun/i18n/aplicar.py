"""Añade a Identity Management el nombre legible de las capacidades propias.

Uso: python aplicar.py <carpeta idm/i18n de APS> <traducciones.json> [<traducciones.json> ...]

Cada módulo trae su <módulo>/i18n/traducciones.json ({"es": {...}, "en": {...}}). El script inserta las claves al
principio del bloque "CAPABILITIES" de <idioma>.json sin reformatear el archivo (conserva sus fines de línea) y
comprueba que sigue siendo JSON válido. Se puede repetir: si una clave ya está, no la vuelve a añadir. Al actualizar
APS esos archivos se reemplazan y hay que volver a aplicarlo.
"""
import json, os, re, sys

if len(sys.argv) < 3:
    sys.exit(__doc__)
carpeta = sys.argv[1]
for archivo in sys.argv[2:]:
    for idioma, claves in json.load(open(archivo, encoding='utf-8')).items():
        ruta = os.path.join(carpeta, f'{idioma}.json')
        if not os.path.isfile(ruta):
            print(f'{ruta}: no existe, se omite {idioma}')
            continue
        texto = open(ruta, encoding='utf-8', newline='').read()  # newline='': no convierte los fines de línea
        nl = '\r\n' if '\r\n' in texto else '\n'
        m = re.search(r'\r?\n([ \t]*)"CAPABILITIES": \{\r?\n([ \t]*)', texto)
        assert m, f'{ruta}: no se encontró el bloque "CAPABILITIES"'
        nuevas = ''.join(f'{json.dumps(k)}: {json.dumps(v, ensure_ascii=False)},{nl}{m.group(2)}'
                         for k, v in claves.items() if f'{json.dumps(k)}:' not in texto)
        texto = texto[:m.end()] + nuevas + texto[m.end():]
        caps = json.loads(texto)['IDM']['SYSTEM-GROUP-MGMT']['CAPABILITIES']  # sigue siendo JSON y la ruta es la esperada
        assert all(k in caps for k in claves), ruta
        open(ruta, 'w', encoding='utf-8', newline='').write(texto)
        print(f'{ruta}: {"añadidas" if nuevas else "ya estaban"} {list(claves)}')
