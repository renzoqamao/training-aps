"""Módulo historico: los endpoints custom/historic-* contra la API pública, con extensiones-comun.jar y
extensiones-historico.jar desplegados (sólo librería estándar).

  APS_BASE (por defecto http://localhost:8080/activiti-app)
  APS_USER / APS_PASS : un administrador (prepara datos y asigna la capacidad)
  APS_TEST_PASS       : clave para el usuario de prueba historico@capacitacion.test (se crea o reutiliza; queda inactivo)

Cada campo del body se envía a la API pública y a la custom, y las respuestas deben ser IDÉNTICAS:
  - como administrador, y como usuario sin la capacidad (misma visibilidad que la pública);
  - como usuario CON la capacidad, la custom debe dar lo mismo que la pública vista por el administrador.
Además: con variables y página llena / start > 0, historic-tasks público da 500 y la custom no; y con más filas
instancia x variable que query.historic.process.limit, historic-process-instances público trunca y la custom no.
Crea y borra al final: un despliegue, sus instancias y el grupo «Capacitación Histórico».
"""
import base64, datetime, json, os, sys, time, urllib.request, urllib.error

BASE = os.environ.get('APS_BASE', 'http://localhost:8080/activiti-app').rstrip('/') + '/api/'
TENANT, T = 'tenant_1', 'tenantId=tenant_1'
EMAIL, GRUPO, CAP = 'historico@capacitacion.test', 'Capacitación Histórico', 'custom-historic-all'
KEY, PADRE = 'historicoDemo', 'historicoPadre'
basic = lambda u, p: 'Basic ' + base64.b64encode(f'{u}:{p}'.encode()).decode()
try:
    ADMIN, PW = basic(os.environ['APS_USER'], os.environ['APS_PASS']), os.environ['APS_TEST_PASS']
except KeyError:
    sys.exit('Define APS_USER, APS_PASS y APS_TEST_PASS')
USUARIO = basic(EMAIL, PW)
PUB = {'p': 'enterprise/historic-process-instances/query', 't': 'enterprise/historic-tasks/query'}
CUS = {'p': 'enterprise/custom/historic-process-instances/query', 't': 'enterprise/custom/historic-tasks/query'}
fallos = 0


def call(method, path, body=None, auth=ADMIN, ok=(200, 201, 204), archivo=None):
    headers, data = {'Authorization': auth}, None
    if archivo:
        b = 'xXcustomXx'
        data = (f'--{b}\r\nContent-Disposition: form-data; name="file"; filename="{os.path.basename(archivo)}"\r\n\r\n'
                ).encode() + open(archivo, 'rb').read() + f'\r\n--{b}--\r\n'.encode()
        headers['Content-Type'] = f'multipart/form-data; boundary={b}'
    elif body is not None:
        data, headers['Content-Type'] = json.dumps(body).encode(), 'application/json'
    try:
        with urllib.request.urlopen(urllib.request.Request(BASE + path, data, headers, method=method)) as r:
            st, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        st, raw = e.code, e.read()
    res = json.loads(raw) if raw and raw[:1] in b'{[' else raw
    if ok is not None:
        assert st in ok, f'{method} {path} -> {st}: {str(res)[:300]}'
    return st, res


def check(cond, msg):
    global fallos
    fallos += not cond
    print(('  OK    ' if cond else '  FALLO ') + msg)


def iso(dt):
    return dt.strftime('%Y-%m-%dT%H:%M:%S.') + f'{dt.microsecond // 1000:03d}Z'


def casos(d):
    """(tipo, nombre, body, total esperado o None) por cada campo del body de la API pública."""
    k = {'processDefinitionKey': KEY}
    var = lambda n, op, v, t=None: [dict(name=n, operation=op, value=v, **({'type': t} if t else {}))]
    p = [
        ('p', 'sin filtros', {}, None),
        ('p', 'processInstanceId', {'processInstanceId': d['H0']}, 1),
        ('p', 'processInstanceIds', {'processInstanceIds': [d['H0'], d['H1']]}, 2),
        ('p', 'processBusinessKey', {'processBusinessKey': 'H-1'}, 1),
        ('p', 'processDefinitionKey', k, 4),
        ('p', 'processDefinitionId', {'processDefinitionId': d['defDemo']}, 4),
        ('p', 'involvedUser', {'involvedUser': str(d['uid'])}, 1),
        ('p', 'superProcessInstanceId', {'superProcessInstanceId': d['P0']}, 1),
        ('p', 'excludeSubprocesses', {**k, 'excludeSubprocesses': True}, 3),
        ('p', 'finished=true', {**k, 'finished': True}, 1),
        ('p', 'finished=false', {**k, 'finished': False}, 3),
        ('p', 'startedAfter', {**k, 'startedAfter': d['antes']}, 4),
        ('p', 'startedBefore', {**k, 'startedBefore': d['antes']}, 0),
        ('p', 'finishedAfter', {**k, 'finishedAfter': d['antes']}, 1),
        ('p', 'finishedBefore', {**k, 'finishedBefore': d['antes']}, 0),
        ('p', 'startedBy', {**k, 'startedBy': str(d['admin'])}, 4),
        ('p', 'variables greaterThan', {**k, 'variables': var('monto', 'greaterThan', 150, 'integer')}, 3),
        ('p', 'variables equals', {**k, 'variables': var('monto', 'equals', 200, 'integer')}, 1),
        ('p', 'variables like', {**k, 'variables': var('cliente', 'like', 'AC%')}, 3),
        ('p', 'variables equalsIgnoreCase', {**k, 'variables': var('cliente', 'equalsIgnoreCase', 'acme')}, 3),
        ('p', 'tenantId', {**k, 'tenantId': TENANT}, 4),
        ('p', 'tenantIdLike', {**k, 'tenantIdLike': 'tenant%'}, 4),
        ('p', 'withoutTenantId', {**k, 'withoutTenantId': True}, 0),
        ('p', 'includeProcessVariables (página no llena)', {**k, 'includeProcessVariables': True}, 4),
        ('p', 'size + start (página 1 de 2)', {**k, 'size': 3, 'start': 1}, 4),
        ('p', 'sort desconocido', {**k, 'sort': 'xx'}, 4),
    ] + [('p', f'sort {s}', {**k, 'sort': s}, 4) for s in (
        'created-desc', 'created-asc', 'ended-desc', 'ended-asc', 'process-instance-id-asc', 'process-instance-id-desc',
        'process-definition-id-asc', 'process-definition-id-desc', 'business-key-asc', 'business-key-desc')]
    t = [
        ('t', 'sin filtros', {}, None),
        ('t', 'taskId', {'taskId': d['t1']}, 1),
        ('t', 'processInstanceId', {'processInstanceId': d['H1']}, 1),
        ('t', 'processBusinessKey', {'processBusinessKey': 'H-1'}, 1),
        ('t', 'processBusinessKeyLike', {**k, 'processBusinessKeyLike': 'H-%'}, 3),
        ('t', 'processDefinitionKey', k, 4),
        ('t', 'processDefinitionKeyLike', {'processDefinitionKeyLike': 'historicoD%'}, 4),
        ('t', 'processDefinitionId', {'processDefinitionId': d['defDemo']}, 4),
        ('t', 'processDefinitionName', {'processDefinitionName': 'Histórico demo'}, 4),
        ('t', 'processDefinitionNameLike', {'processDefinitionNameLike': 'Histórico d%'}, 4),
        ('t', 'executionId', {'executionId': d['ex1']}, 1),
        ('t', 'taskName', {**k, 'taskName': 'Revisar'}, 4),
        ('t', 'taskNameLike', {**k, 'taskNameLike': 'Rev%'}, 4),
        ('t', 'taskDescription', {**k, 'taskDescription': 'Revisar la solicitud'}, 4),
        ('t', 'taskDescriptionLike', {**k, 'taskDescriptionLike': '%solicitud'}, 4),
        ('t', 'taskDefinitionKey', {**k, 'taskDefinitionKey': 'revisar'}, 4),
        ('t', 'taskDefinitionKeyLike', {**k, 'taskDefinitionKeyLike': 'rev%'}, 4),
        ('t', 'taskDeleteReason', {**k, 'taskDeleteReason': 'completed'}, None),
        ('t', 'taskDeleteReasonLike', {**k, 'taskDeleteReasonLike': 'comp%'}, None),
        ('t', 'taskAssignee', {**k, 'taskAssignee': str(d['uid'])}, 1),
        ('t', 'taskAssigneeLike', {**k, 'taskAssigneeLike': str(d['uid'])}, 1),
        ('t', 'taskOwner', {**k, 'taskOwner': str(d['admin'])}, 1),
        ('t', 'taskOwnerLike', {**k, 'taskOwnerLike': str(d['admin'])}, 1),
        ('t', 'taskInvolvedUser', {**k, 'taskInvolvedUser': str(d['uid'])}, 1),
        ('t', 'taskPriority', {**k, 'taskPriority': 50}, 1),
        ('t', 'taskMinPriority', {**k, 'taskMinPriority': 60}, 2),
        ('t', 'taskMaxPriority', {**k, 'taskMaxPriority': 40}, 1),
        ('t', 'finished=true', {**k, 'finished': True}, 1),
        ('t', 'finished=false', {**k, 'finished': False}, 3),
        ('t', 'processFinished=true', {**k, 'processFinished': True}, 1),
        ('t', 'processFinished=false', {**k, 'processFinished': False}, 3),
        ('t', 'parentTaskId', {**k, 'parentTaskId': 'no-existe'}, 0),
        ('t', 'dueDate', {**k, 'dueDate': d['vence']}, 4),
        ('t', 'dueDateAfter', {**k, 'dueDateAfter': d['antes']}, 4),
        ('t', 'dueDateBefore', {**k, 'dueDateBefore': d['antes']}, 0),
        ('t', 'withoutDueDate', {**k, 'withoutDueDate': True}, 0),
        ('t', 'taskCreatedOn', {**k, 'taskCreatedOn': d['antes']}, 0),
        ('t', 'taskCreatedBefore', {**k, 'taskCreatedBefore': d['antes']}, 0),
        ('t', 'taskCreatedAfter', {**k, 'taskCreatedAfter': d['antes']}, 4),
        ('t', 'taskCompletedOn', {**k, 'taskCompletedOn': d['antes']}, 0),
        ('t', 'taskCompletedBefore', {**k, 'taskCompletedBefore': d['antes']}, 0),
        ('t', 'taskCompletedAfter', {**k, 'taskCompletedAfter': d['antes']}, 1),
        ('t', 'taskVariables', {**k, 'taskVariables': var('nota', 'equals', 'ok')}, 1),
        ('t', 'processVariables', {**k, 'processVariables': var('monto', 'greaterThanOrEquals', 200, 'integer')}, 3),
        ('t', 'tenantId', {**k, 'tenantId': TENANT}, 4),
        ('t', 'tenantIdLike', {**k, 'tenantIdLike': 'tenant%'}, 4),
        ('t', 'withoutTenantId', {**k, 'withoutTenantId': True}, 0),
        ('t', 'taskCandidateGroup', {**k, 'taskCandidateGroup': 'no-existe'}, 0),
        ('t', 'includeProcessVariables + includeTaskLocalVariables (página no llena)',
         {**k, 'includeProcessVariables': True, 'includeTaskLocalVariables': True}, 4),
        ('t', 'size + start (página 1 de 2)', {**k, 'size': 3, 'start': 1}, 4),
        ('t', 'sort desconocido', {**k, 'sort': 'xx'}, 4),
    ] + [('t', f'sort {s}', {**k, 'sort': s}, 4) for s in (
        'created-desc', 'created-asc', 'ended-desc', 'ended-asc', 'task-id-asc', 'task-id-desc',
        'process-instance-id-asc', 'process-instance-id-desc', 'process-definition-id-asc', 'process-definition-id-desc')]
    return p + t


def paridad(titulo, d, auth_custom, auth_publica, total_ok):
    print(titulo)
    malos, lista = [], casos(d)
    for tipo, nombre, body, total in lista:
        sp, rp = call('POST', PUB[tipo], body, auth=auth_publica, ok=None)
        sc, rc = call('POST', CUS[tipo], body, auth=auth_custom, ok=None)
        # misma respuesta (incluido el mismo error); en las vistas con todo el tenant, además 200 y el total esperado
        bien = sp == sc and rp == rc and (not total_ok or (sp == 200 and (total is None or rc['total'] == total)))
        if not bien:
            malos.append(f"{'procesos' if tipo == 'p' else 'tareas'} {nombre}: pública {sp} {str(rp)[:150]} / custom {sc} {str(rc)[:150]}")
    n = len(lista)
    check(not malos, f'{n - len(malos)}/{n} bodies con respuesta idéntica' + ''.join('\n          ' + m for m in malos))


# --- preparación (admin)
for g in call('GET', 'enterprise/admin/groups?tenantId=1&functional=true')[1]:
    if g['name'] == GRUPO:  # restos de una ejecución anterior
        for _ in range(2):  # el primer DELETE puede dejarlo inactive
            call('DELETE', f"enterprise/admin/groups/{g['id']}", ok=None)
found = call('GET', f'enterprise/admin/users?tenantId=1&filter={EMAIL}')[1]['data']
if found:
    uid = found[0]['id']
    call('PUT', 'enterprise/admin/users', {'users': [uid], 'status': 'active', 'password': PW})
else:
    uid = call('POST', 'enterprise/admin/users', {'email': EMAIL, 'firstName': 'Custom', 'lastName': 'Historico', 'password': PW,
                                                  'tenantId': 1, 'type': 'enterprise', 'status': 'active'})[1]['id']
admin = call('GET', 'enterprise/profile')[1]['id']
dep = call('POST', f'repository/deployments?{T}', archivo=os.path.join(os.path.dirname(os.path.abspath(__file__)), 'ejemplos', 'historicoDemo.bpmn20.xml'))[1]['id']
gid = None
try:
    antes = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(seconds=5)
    vence = '2030-01-01T00:00:00.000Z'
    comunes = lambda m, pr: [{'name': 'monto', 'value': m}, {'name': 'prioridad', 'value': pr},
                             {'name': 'vence', 'value': vence, 'type': 'date'}, {'name': 'cliente', 'value': 'ACME'}]
    H = []
    for i in range(3):
        H.append(call('POST', f'runtime/process-instances?{T}', {'processDefinitionKey': KEY, 'tenantId': TENANT,
                      'businessKey': f'H-{i}', 'variables': comunes(100 * (i + 1), 30 + 20 * i)})[1]['id'])
        time.sleep(0.05)  # fechas de inicio distintas: orden determinista
    P0 = call('POST', f'runtime/process-instances?{T}', {'processDefinitionKey': PADRE, 'tenantId': TENANT,
              'businessKey': 'P-0', 'variables': comunes(999, 90)})[1]['id']
    hijo = call('GET', f'runtime/process-instances?{T}&superProcessInstanceId={P0}')[1]['data'][0]['id']
    tarea = lambda pi: call('GET', f'runtime/tasks?{T}&processInstanceId={pi}')[1]['data'][0]
    t0, t1, t2 = tarea(H[0]), tarea(H[1]), tarea(H[2])
    call('POST', f"runtime/tasks/{t0['id']}/variables", [{'name': 'nota', 'value': 'ok', 'scope': 'local'}])
    call('POST', f"runtime/tasks/{t0['id']}", {'action': 'complete', 'variables': [{'name': 'aprobado', 'value': True}]})
    call('PUT', f"runtime/tasks/{t1['id']}", {'owner': str(admin)})
    call('PUT', f"runtime/tasks/{t2['id']}", {'assignee': str(uid)})  # el usuario de prueba participa SÓLO en H-2
    defDemo = call('GET', f'repository/process-definitions?{T}&deploymentId={dep}&key={KEY}')[1]['data'][0]['id']
    d = dict(H0=H[0], H1=H[1], H2=H[2], P0=P0, t1=t1['id'], ex1=t1['executionId'], defDemo=defDemo, uid=uid,
             admin=admin, antes=iso(antes), vence=vence)
    nuestras = H + [P0, hijo]

    paridad('1. Administrador: cada campo del body, pública vs custom', d, ADMIN, ADMIN, True)

    print('2. Usuario SIN la capacidad: misma visibilidad que la pública')
    paridad('   (cada campo del body)', d, USUARIO, USUARIO, False)
    ids = lambda tipo: sorted({x.get('processInstanceId') or x['id'] for x in call('POST', CUS[tipo], {}, auth=USUARIO)[1]['data']} & set(nuestras))
    check(ids('p') == [H[2]] and ids('t') == [H[2]], 'sólo ve H-2 (donde participa), en procesos y tareas')
    sp = call('POST', PUB['t'], {'processInstanceId': H[0]}, auth=USUARIO, ok=None)[0]
    sc = call('POST', CUS['t'], {'processInstanceId': H[0]}, auth=USUARIO, ok=None)[0]
    check(sp == sc == 403, f'tareas de una instancia ajena: pública {sp} / custom {sc}')

    print('3. Se asigna la capacidad (API oficial de grupos)')
    gid = call('POST', 'enterprise/admin/groups', {'name': GRUPO, 'tenantId': 1, 'type': 1})[1]['id']
    check(CAP in call('GET', f'enterprise/admin/groups/{gid}/potential-capabilities')[1], f'{CAP} aparece como disponible')
    call('POST', f'enterprise/admin/groups/{gid}/capabilities', {'capabilities': [CAP]})
    call('POST', f'enterprise/admin/groups/{gid}/members/{uid}')

    paridad('4. Usuario CON la capacidad: la custom da lo mismo que la pública vista por el administrador', d, USUARIO, ADMIN, True)
    st = call('GET', f'history/historic-process-instances?{T}', auth=USUARIO, ok=None)[0]
    check(st == 403, f'sigue sin ser admin: API del motor -> HTTP {st}')

    print('5. Variables con página llena o start > 0 (el 500 de la pública es sólo de historic-tasks)')
    completo = {}
    for tipo, extra in (('p', {'includeProcessVariables': True}),
                        ('t', {'includeProcessVariables': True, 'includeTaskLocalVariables': True})):
        completo[tipo] = call('POST', CUS[tipo], {'processDefinitionKey': KEY, **extra}, auth=USUARIO)[1]['data']
        for pag in ({'size': 1}, {'size': 2, 'start': 1}):
            body = {'processDefinitionKey': KEY, **extra, **pag}
            sp = call('POST', PUB[tipo], body, ok=None)[0]
            sc, rc = call('POST', CUS[tipo], body, auth=USUARIO, ok=None)
            ini = pag.get('start', 0) * pag['size']
            esperado_pub = 500 if tipo == 't' else 200
            check(sp == esperado_pub and sc == 200 and rc['data'] == completo[tipo][ini:ini + pag['size']] and rc['total'] == 4,
                  f"{'procesos' if tipo == 'p' else 'tareas'} {pag}: pública HTTP {sp} / custom HTTP {sc}, total {rc.get('total') if sc == 200 else rc}")
    v = {x['name'] for t in completo['t'] if t['processInstanceId'] == H[0] for x in t['variables']}
    check({'nota', 'aprobado', 'monto'} <= v, f'tarea de H-0 con variables locales y de proceso: {sorted(v)}')
    print('6. Truncado: con includeProcessVariables el motor corta las filas instancia x variable en query.historic.process.limit')
    LIMITE = int(os.environ.get('APS_HISTORIC_PROCESS_LIMIT', '20000'))  # valor por defecto de activiti-app.properties
    n, nv = 30, LIMITE // 30 + 30  # 30 instancias con más filas en total que el límite
    for i in range(n):
        call('POST', f'runtime/process-instances?{T}', {'processDefinitionKey': KEY, 'tenantId': TENANT, 'businessKey': f'T-{i:02d}',
             'variables': comunes(1, 50) + [{'name': f'v{j}', 'value': j} for j in range(nv)]})
    body = {'processDefinitionKey': KEY, 'includeProcessVariables': True, 'size': 50}
    sp, rp = call('POST', PUB['p'], body, ok=None)
    sc, rc = call('POST', CUS['p'], body, auth=USUARIO, ok=None)
    nvars = lambda r: sorted({len(x['variables']) for x in r['data'] if (x['businessKey'] or '').startswith('T-')})
    tot = n * (nv + 4)
    check(sp == 200 and (len(rp['data']) < n + 4 or nvars(rp) != [nv + 4]),
          f'pública ({tot} filas > {LIMITE}): {len(rp["data"])} de {n + 4} instancias, variables por instancia {nvars(rp)} -> truncado')
    check(sc == 200 and len(rc['data']) == n + 4 and nvars(rc) == [nv + 4],
          f'custom: {len(rc["data"])} de {n + 4} instancias, variables por instancia {nvars(rc)} -> completo')
    # lo mismo en tareas con query.historic.task.limit (filas tarea x variable de proceso); página no llena: sin el 500
    completas = lambda r: sum(len(x['variables']) == nv + 4 for x in r['data'])
    sp, rp = call('POST', PUB['t'], body, ok=None)
    sc, rc = call('POST', CUS['t'], body, auth=USUARIO, ok=None)
    check(sp == 200 and completas(rp) < n, f'tareas pública: {len(rp["data"])} de {n + 4} tareas, {completas(rp)} de {n} con todas sus variables -> truncado')
    check(sc == 200 and len(rc['data']) == n + 4 and completas(rc) == n,
          f'tareas custom: {len(rc["data"])} de {n + 4} tareas, {completas(rc)} de {n} con todas sus variables -> completo')

    print('7. Swagger de APS (/activiti-app/v3/api-docs, el del API Explorer)')
    req = urllib.request.Request(BASE.replace('/api/', '/v3/api-docs'), headers={'Authorization': ADMIN})
    sw = json.load(urllib.request.urlopen(req))
    for tipo in ('p', 't'):
        pub, cus = sw['paths'].get('/activiti-app/api/' + PUB[tipo], {}).get('post', {}), sw['paths'].get('/activiti-app/api/' + CUS[tipo], {}).get('post', {})
        check(cus and cus['requestBody'] == pub['requestBody'] and cus['responses']['200'] == pub['responses']['200'] and cus['tags'] == ['custom-historic'],
              f'{CUS[tipo]}: documentado con el mismo body y respuesta que la pública')
finally:
    if gid:
        for _ in range(2):
            call('DELETE', f'enterprise/admin/groups/{gid}', ok=None)
    call('DELETE', f'repository/deployments/{dep}?cascade=true')
    call('PUT', 'enterprise/admin/users', {'users': [uid], 'status': 'inactive'})

print('\nTodo OK' if not fallos else f'\n{fallos} FALLO(S)')
sys.exit(1 if fallos else 0)
