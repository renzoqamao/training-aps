"""Módulo comun: el jar está cargado, su endpoint responde y el Swagger de APS lo documenta.
Opcional: APS_TEST_PASS crea o reutiliza el usuario sin capacidades comun@capacitacion.test (queda inactivo)."""
import json, os, sys, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
import aps
from aps import call, check, done

print('1. Endpoint propio (puente com.activiti.extension.api)')
st, caps = call('GET', 'enterprise/custom/capacidades', ok=None)
check(st == 200 and isinstance(caps, dict), f'GET /enterprise/custom/capacidades -> {st} {caps}')

print('2. Swagger de APS (lo que muestra el API Explorer)')
req = urllib.request.Request(aps.BASE.replace('/api/', '/v3/api-docs'), headers={'Authorization': aps.AUTH})
with urllib.request.urlopen(req) as r:  # fuera de /api: no sirve call()
    paths = json.load(r).get('paths', {})
check('/activiti-app/api/enterprise/custom/capacidades' in paths, 'el Swagger de APS incluye /enterprise/custom/capacidades')

print('3. Un usuario sin capacidades usa /enterprise/custom, pero no la API del motor')
pw = os.environ.get('APS_TEST_PASS')
if pw:
    email = 'comun@capacitacion.test'
    found = [u for u in call('GET', f'enterprise/admin/users?tenantId=1&filter={email}')[1]['data'] if u['email'] == email]
    if found:
        uid = found[0]['id']
        call('PUT', 'enterprise/admin/users', {'users': [uid], 'status': 'active', 'password': pw})
    else:
        uid = call('POST', 'enterprise/admin/users', {'email': email, 'firstName': 'Comun', 'lastName': 'Capacitacion', 'password': pw,
                                                      'tenantId': 1, 'type': 'enterprise', 'status': 'active'})[1]['id']
    try:
        st = call('GET', 'enterprise/custom/capacidades', user=(email, pw), ok=None)[0]
        check(st == 200, f'un usuario sin capacidades usa /enterprise/custom/... -> {st}')
        st = call('GET', 'management/engine', user=(email, pw), ok=None)[0]
        check(st == 403, f'el mismo usuario en la API del motor -> {st}')
    finally:
        call('PUT', 'enterprise/admin/users', {'users': [uid], 'status': 'inactive'})
else:
    print('   (omitido: define APS_TEST_PASS)')
done()
