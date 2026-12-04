"""Identidad y permisos: tenencia, grupos de sistema y funcionales, capacidades, visibilidad y suplantación.

Además de APS_USER / APS_PASS (un administrador) necesita APS_TEST_PASS: la clave para los usuarios de prueba
ana, bruno, carla, elena e integracion (@capacitacion.test). Se crean o se reutilizan y al final quedan inactivos
(APS no permite borrar usuarios). Crea y borra: los grupos «Capacitación …» y la app «Capacitacion Identidad».
"""
import os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, publish_app, unpublish_app, check, done, T

PW = os.environ.get('APS_TEST_PASS') or sys.exit('Define APS_TEST_PASS (clave para los usuarios de prueba).')
APP = 'Capacitacion Identidad'
NOMBRES = ['ana', 'bruno', 'carla', 'elena', 'integracion']
MAIL = {n: f'{n}@capacitacion.test' for n in NOMBRES}
U = {n: (MAIL[n], PW) for n in NOMBRES}
ID, grupos = {}, []


def usuario(n):
    found = [u for u in call('GET', f'enterprise/admin/users?tenantId=1&filter={MAIL[n]}')[1]['data'] if u['email'] == MAIL[n]]
    if found:  # la clave sólo se cambia con la actualización masiva (PUT /admin/users)
        call('PUT', 'enterprise/admin/users', {'users': [found[0]['id']], 'status': 'active', 'password': PW})
        return found[0]['id']
    return call('POST', 'enterprise/admin/users', {'email': MAIL[n], 'firstName': n.capitalize(), 'lastName': 'Capacitacion',
                                                   'password': PW, 'tenantId': 1, 'type': 'enterprise', 'status': 'active'})[1]['id']


def grupo(nombre, tipo, miembros, capacidades=()):
    """tipo 0 = de sistema (da capacidades), 1 = funcional (equipos que reciben tareas)."""
    g = call('POST', 'enterprise/admin/groups', {'name': nombre, 'tenantId': 1, 'type': tipo})[1]['id']
    grupos.append(g)
    for m in miembros:
        call('POST', f'enterprise/admin/groups/{g}/members/{ID[m]}')
    if capacidades:
        call('POST', f'enterprise/admin/groups/{g}/capabilities', {'capabilities': list(capacidades)})
    return g


def como(n, **cab):
    """Cabeceras de suplantación: el administrador actúa como n (por email)."""
    return {'activiti-user': MAIL[n], 'activiti-user-value-type': 'userEmailType', **cab}


def total(path, body, **kw):
    return call('POST', path, body, **kw)[1]['total']


for n in NOMBRES:
    ID[n] = usuario(n)
for g in call('GET', 'enterprise/admin/groups?tenantId=1&functional=true')[1] + call('GET', 'enterprise/admin/groups?tenantId=1')[1]:
    if g['name'].startswith('Capacitación '):  # restos de una ejecución anterior
        call('DELETE', f"enterprise/admin/groups/{g['id']}", ok=None)
pis = []
try:
    print('1. Tenencia')
    perfil = call('GET', 'enterprise/profile', user=U['ana'])[1]
    check(perfil['tenantId'] == 1, f"la API pública numera la tenencia: tenantId = {perfil['tenantId']}")
    check(call('GET', 'enterprise/admin/users', ok=None)[0] == 403, 'GET /admin/users sin ?tenantId=1 -> 403, también para el administrador')
    check(call('GET', 'enterprise/admin/users?tenantId=1')[0] == 200, 'GET /admin/users?tenantId=1 -> 200')
    tenants = call('GET', 'enterprise/admin/tenants')[1]
    check(any(t['id'] == 1 for t in tenants), f"GET /admin/tenants -> {[(t['id'], t['name']) for t in tenants]}")
    lic = call('GET', 'enterprise/license')[1]
    print(f"      licencia multiTenant = {lic.get('multiTenant')}")

    print('2. Grupos de sistema (capacidades) y funcionales (equipos)')
    aprob = grupo('Capacitación Aprobadores', 1, ['bruno', 'carla'])
    audit = grupo('Capacitación Auditores', 0, ['elena'], ['tenant-admin'])
    integ = grupo('Capacitación Integraciones', 0, ['integracion'], ['tenant-admin-api'])
    pot = call('GET', f'enterprise/admin/groups/{integ}/potential-capabilities')[1]
    check('tenant-admin' in pot and 'tenant-mgmt' not in pot, f'capacidades que se pueden asignar: {sorted(pot)}')

    print('3. Qué abre cada capacidad')
    for n, admin, motor in (('ana', 403, 403), ('integracion', 403, 200), ('elena', 200, 200)):
        st_a = call('GET', 'enterprise/admin/users?tenantId=1', user=U[n], ok=None)[0]
        st_m = call('GET', 'management/engine', user=U[n], ok=None)[0]
        check((st_a, st_m) == (admin, motor), f'{n}: /enterprise/admin/users -> {st_a}, API del motor -> {st_m}')

    print('3b. La capacidad es lo que cuenta, no el grupo que la tiene')
    h_e = total('enterprise/historic-process-instances/query', {}, user=U['elena'])
    h_a = total('enterprise/historic-process-instances/query', {})
    check(h_e == h_a, f'histórico de toda la tenencia: elena (Auditores, sólo tenant-admin) ve {h_e}; admin (Administrators) ve {h_a}')
    print('      (en el grupo funcional Aprobadores, sólo por API: la interfaz no ofrece capacidades en la pestaña Organización)')
    for cap, esperado in (('tenant-admin-api', (200, 403)), ('tenant-admin', (200, 200))):
        call('POST', f'enterprise/admin/groups/{aprob}/capabilities', {'capabilities': [cap]})
        st = (call('GET', 'management/engine', user=U['bruno'], ok=None)[0],
              call('GET', 'enterprise/admin/users?tenantId=1', user=U['bruno'], ok=None)[0])
        check(st == esperado, f'{cap} en un grupo FUNCIONAL también funciona: bruno -> API del motor {st[0]}, /admin/users {st[1]}')
        for c in call('GET', f'enterprise/admin/groups/{aprob}')[1].get('capabilities') or []:
            call('DELETE', f"enterprise/admin/groups/{aprob}/capabilities/{c['id']}")
    st = (call('GET', 'management/engine', user=U['bruno'], ok=None)[0], call('GET', 'enterprise/admin/users?tenantId=1', user=U['bruno'], ok=None)[0])
    check(st == (403, 403), f'al quitarla lo pierde al instante: {st}')

    print('3c. Grupos relacionados: el grupo funcional hereda las capacidades del de sistema')
    rel = lambda sis, metodo='POST': call(metodo, f'enterprise/admin/groups/{sis}/related-groups/{aprob}?type=system-to-functional')
    rel(integ)
    check(call('GET', 'management/engine', user=U['bruno'], ok=None)[0] == 200, 'Aprobadores relacionado con Integraciones: bruno entra a la API del motor')
    check(call('GET', 'enterprise/admin/users?tenantId=1', user=U['bruno'], ok=None)[0] == 403, 'pero no administra (/admin/users -> 403)')
    rel(integ, 'DELETE')
    check(call('GET', 'management/engine', user=U['bruno'], ok=None)[0] == 403, 'al quitar la relación lo pierde al instante')
    rel(audit)
    try:
        check(call('GET', 'enterprise/admin/users?tenantId=1', user=U['bruno'], ok=None)[0] == 200,
              'Aprobadores relacionado con Auditores: bruno administra usuarios (/admin/users -> 200)')
        p = call('GET', 'enterprise/profile', user=U['bruno'])[1]
        miembros = [m['id'] for m in call('GET', f'enterprise/admin/groups/{audit}/users')[1]['data']]
        check(not p.get('capabilities') and ID['bruno'] not in miembros,
              f"y no se nota: /profile capabilities = {p.get('capabilities')}, bruno no figura entre los miembros de Auditores")
    finally:
        rel(audit, 'DELETE')

    propias = [c for c in call('GET', f'enterprise/admin/groups/{integ}/potential-capabilities')[1] if c.startswith('custom-')]
    if propias:
        print(f'3d. Una capacidad creada por una extensión ({propias[0]}) no da nada por sí sola')
        prop = grupo('Capacitación Propia', 0, ['carla'], [propias[0]])
        st_a = call('GET', 'enterprise/admin/users?tenantId=1', user=U['carla'], ok=None)[0]
        st_m = call('GET', 'management/engine', user=U['carla'], ok=None)[0]
        check((st_a, st_m) == (403, 403), f'carla con {propias[0]}: /admin/users -> {st_a}, API del motor -> {st_m}')
        call('POST', f'enterprise/admin/groups/{prop}/capabilities', {'capabilities': ['tenant-admin-api']})
        check(call('GET', 'management/engine', user=U['carla'], ok=None)[0] == 200, 'mismo grupo + tenant-admin-api: ya entra a la API del motor')
        call('DELETE', f'enterprise/admin/groups/{prop}/members/{ID["carla"]}')
    else:
        print('3d. (omitido: no hay capacidades propias instaladas)')

    print('4. Visibilidad: quién ve la solicitud de ana')
    with open(os.path.join(HERE, 'solicitudIdentidad.bpmn20.xml'), encoding='utf-8') as f:
        bpmn = f.read().replace('GRUPO_APROBADORES', str(aprob))
    tmp = os.path.join(tempfile.mkdtemp(), 'solicitudIdentidad.bpmn20.xml')
    with open(tmp, 'w', encoding='utf-8') as f:
        f.write(bpmn)
    pd = publish_app(tmp, APP, share_with=[ID['ana']])['processDefinitionId']
    q = {'processDefinitionId': pd}
    pi = call('POST', 'enterprise/process-instances', {'processDefinitionId': pd, 'name': 'Solicitud de ana'}, user=U['ana'])[1]['id']
    pis.append(pi)
    tarea = call('POST', 'enterprise/tasks/query', {'processInstanceId': pi, 'assignment': 'candidate'}, user=U['bruno'])[1]['data']
    check(len(tarea) == 1, 'bruno (Aprobadores) ve «Aprobar» en la cola de su grupo')
    tid = tarea[0]['id']
    check(total('enterprise/process-instances/query', q, user=U['bruno']) == 0,
          'bruno no ve la instancia en su lista: tener la tarea en la cola no basta')
    check(call('GET', f'enterprise/process-instances/{pi}', user=U['bruno'], ok=None)[0] == 200,
          'pero bruno sí abre la instancia por id mientras la tarea está en su cola')
    check(total('enterprise/process-instances/query', q, user=U['ana']) == 1, 'ana ve su instancia (la inició)')
    check(call('GET', f'enterprise/tasks/{tid}', user=U['ana'], ok=None)[0] == 200, 'ana abre la tarea por id, aunque no está en su cola')
    check(total('enterprise/process-instances/query', q, user=U['elena']) == 0,
          'elena (tenant-admin) no la ve con process-instances/query: sólo trae aquello en que participa')
    check(total('enterprise/historic-process-instances/query', q, user=U['elena']) == 1, 'elena sí la ve con historic-process-instances/query')
    check(total('enterprise/historic-process-instances/query', q, user=U['integracion']) == 0,
          'integracion (tenant-admin-api) no ve nada ajeno en la API pública')

    print('5. Al reclamar, el resto del grupo pierde la tarea')
    call('PUT', f'enterprise/tasks/{tid}/action/claim', user=U['bruno'])
    check(call('GET', f'enterprise/tasks/{tid}', user=U['carla'], ok=None)[0] == 403, 'carla (mismo grupo) ya no la abre: 403')
    check(total('enterprise/process-instances/query', q, user=U['bruno']) == 1, 'bruno, ya asignado, ve la instancia en su lista')
    call('PUT', f'enterprise/tasks/{tid}/action/unclaim', user=U['bruno'])

    print('6. Suplantación: identidad')
    perfil = lambda **kw: call('GET', 'enterprise/profile', ok=None, **kw)
    check(perfil(headers=como('ana'))[1]['email'] == MAIL['ana'], 'admin + cabeceras de ana (email) -> /profile responde ana')
    check(perfil(headers={'activiti-user': str(ID['ana']), 'activiti-user-value-type': 'userIdType'})[1]['email'] == MAIL['ana'],
          'por id (userIdType) también')
    check(perfil(headers={'activiti-user': MAIL['ana']})[1]['email'] != MAIL['ana'], 'sin activiti-user-value-type: se ignora, sigue siendo admin')
    check(perfil(headers=como('ana', **{'activiti-user': 'nadie@capacitacion.test'}))[0] == 401, 'un usuario que no existe -> 401')
    check(perfil(user=U['elena'], headers=como('ana'))[1]['email'] == MAIL['ana'], 'elena (tenant-admin) también suplanta')
    st, r = perfil(user=U['integracion'], headers=como('ana'))
    check(st == 200 and r['email'] == MAIL['integracion'], 'integracion (tenant-admin-api): 200, pero las cabeceras se ignoran sin aviso')
    check(perfil(user=U['bruno'], headers=como('elena'))[1]['email'] == MAIL['bruno'], 'bruno (sin capacidades) no puede hacerse pasar por elena')

    print('7. Suplantación: cambia la identidad, no los permisos')
    como_ana = como('ana')
    check(total('enterprise/tasks/query', {'processInstanceId': pi, 'assignment': 'candidate'}, headers=como('bruno')) == 1,
          'tasks/query «como bruno» -> la cola de bruno')
    h_ana = total('enterprise/historic-process-instances/query', {}, user=U['ana'])
    h_sup = total('enterprise/historic-process-instances/query', {}, headers=como_ana)
    check(h_sup > h_ana, f'historic-process-instances/query: ana ve {h_ana}; «como ana» ve {h_sup} (lo de la cuenta real)')
    check(call('GET', 'enterprise/admin/users?tenantId=1', headers=como_ana, ok=None)[0] == 200,
          '/admin/users «como ana» -> 200, aunque ana por sí misma recibe 403')
    otro = call('POST', f'runtime/process-instances?{T}', {'processDefinitionId': pd}, headers=como_ana)[1]['id']
    pis.append(otro)
    quien = call('GET', f'history/historic-process-instances/{otro}')[1]['startUserId']
    admin_id = str(call('GET', 'enterprise/profile')[1]['id'])
    check(quien == admin_id, f'API del motor: las cabeceras se ignoran; inicia la cuenta real (startUserId {quien} = admin)')

    print('8. Suplantación: las acciones quedan a nombre del suplantado')
    call('PUT', f'enterprise/tasks/{tid}/action/claim', headers=como('bruno'))
    call('PUT', f'enterprise/tasks/{tid}/action/complete', headers=como('bruno'))
    h = call('POST', 'enterprise/historic-tasks/query', {'taskId': tid})[1]['data'][0]
    check(str(h['assignee']['id']) == str(ID['bruno']) and h['endDate'], '«Aprobar» queda asignada y completada por bruno, sin rastro del admin')
    conf = call('POST', 'enterprise/tasks/query', {'processInstanceId': pi}, headers=como_ana)[1]['data'][0]
    call('PUT', f"enterprise/tasks/{conf['id']}/action/complete", headers=como_ana)
    ini = call('GET', f'enterprise/process-instances/{pi}')[1]
    check(str(ini['startedBy']['id']) == str(ID['ana']) and ini['ended'], 'la instancia la inició ana y terminó con «Confirmar» completada «como ana»')

    print('8b. tenant-admin-api en la API del motor: ve y completa lo ajeno')
    lista = call('GET', f'runtime/process-instances?{T}&processDefinitionId={pd}', user=U['integracion'])[1]['data']
    check(any(x['id'] == otro for x in lista), 'integracion lista las instancias de otros (sin filtro de visibilidad)')
    t_otro = call('GET', f'runtime/tasks?{T}&processInstanceId={otro}', user=U['integracion'])[1]['data'][0]
    check(t_otro['assignee'] is None, f"«{t_otro['name']}» de esa instancia está en la cola de Aprobadores, sin asignar")
    st = call('POST', f"runtime/tasks/{t_otro['id']}", {'action': 'complete'}, user=U['integracion'], ok=None)[0]
    check(st == 200, f'integracion la completa por la API del motor sin ser candidata ni asignada -> {st}')

    print('9. Lo terminado de ana sin el histórico: process-instances/query y tasks/query con state')
    for body, path, qui in (({**q, 'state': 'completed'}, 'enterprise/process-instances/query', 'instancias terminadas'),
                            ({**q, 'state': 'all'}, 'enterprise/process-instances/query', 'instancias (todas)'),
                            ({'processInstanceId': pi, 'state': 'completed'}, 'enterprise/tasks/query', 'tareas terminadas')):
        propio, sup = total(path, body, user=U['ana']), total(path, body, headers=como_ana)
        check(propio == sup and propio > 0, f'{qui}: ana ve {propio}; «como ana» ve {sup}')
finally:
    for p in pis:
        call('DELETE', f'enterprise/process-instances/{p}', ok=None)
    unpublish_app(APP)
    for g in grupos:  # el primer DELETE de un grupo funcional que tuvo tareas lo deja inactive; el segundo lo borra
        for _ in range(2):
            call('DELETE', f'enterprise/admin/groups/{g}', ok=None)
    call('PUT', 'enterprise/admin/users', {'users': list(ID.values()), 'status': 'inactive'})
done()
