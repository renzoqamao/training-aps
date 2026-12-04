"""Módulo reglas: validaciones, aprobación restringida y reasignación restringida desde custom-reglas.json.

Además de APS_USER / APS_PASS (un administrador) necesita:
  APS_TEST_PASS : clave para los usuarios de prueba reglas.*@capacitacion.test (se crean o reutilizan; quedan inactivos)
  APS_REGLAS    : ruta LOCAL del custom-reglas.json que lee el servidor (en Docker, el archivo montado en
                  /usr/local/tomcat/lib). La prueba escribe ahí ejemplos/custom-reglas.json y al final deja lo que había.
Crea y borra los grupos «Capacitación …» y el despliegue de ejemplos/solicitudCompra.bpmn20.xml. Con los módulos
grupos y supervision instalados prueba además al jefe del grupo y al supervisor.
"""
import datetime, json, os, sys, time
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, deploy, undeploy, check, done, T, TENANT

PW = os.environ.get('APS_TEST_PASS') or sys.exit('Define APS_TEST_PASS (clave para los usuarios de prueba).')
REGLAS = os.environ.get('APS_REGLAS') or sys.exit('Define APS_REGLAS (ruta local del custom-reglas.json del servidor).')
ROLES = {'A': 'asignado', 'I': 'involucrado', 'C': 'candidato', 'M': 'jefe del grupo', 'N': 'sin relación',
         'S': 'comprador senior', 'TA': 'tenant-admin', 'AP': 'custom-task-approver', 'RE': 'custom-task-reassign',
         'SUP': 'custom-task-supervisor'}
MAIL = {r: f'reglas.{r.lower()}@capacitacion.test' for r in ROLES}
U = {r: (m, PW) for r, m in MAIL.items()}
ID, grupos = {}, []
SENIOR = 'Capacitación Compradores senior'


def usuario(r):
    found = [u for u in call('GET', f'enterprise/admin/users?tenantId=1&filter={MAIL[r]}')[1]['data'] if u['email'] == MAIL[r]]
    if found:
        call('PUT', 'enterprise/admin/users', {'users': [found[0]['id']], 'status': 'active', 'password': PW})
        return found[0]['id']
    return call('POST', 'enterprise/admin/users', {'email': MAIL[r], 'firstName': 'Reglas', 'lastName': ROLES[r],
                                                   'password': PW, 'tenantId': 1, 'type': 'enterprise', 'status': 'active'})[1]['id']


def grupo(nombre, tipo, miembros=(), capacidades=()):
    g = call('POST', 'enterprise/admin/groups', {'name': nombre, 'tenantId': 1, 'type': tipo})[1]['id']
    grupos.append(g)
    for m in miembros:
        call('POST', f'enterprise/admin/groups/{g}/members/{ID[m]}')
    if capacidades:
        call('POST', f'enterprise/admin/groups/{g}/capabilities', {'capabilities': list(capacidades)})
    return g


def borrar_grupos():
    for g in call('GET', 'enterprise/admin/groups?tenantId=1&functional=true')[1] + call('GET', 'enterprise/admin/groups?tenantId=1')[1]:
        if g['name'].startswith('Capacitación ') and g['id'] not in grupos:
            grupos.append(g['id'])
    for g in grupos:  # el primer DELETE de un grupo funcional que tuvo tareas lo deja inactive; el segundo lo borra
        for _ in range(2):
            call('DELETE', f'enterprise/admin/groups/{g}', ok=None)
    grupos.clear()


def escribir_reglas(texto):
    with open(REGLAS, 'w', encoding='utf-8') as f:  # escribe sobre el mismo archivo: un volumen de un archivo sigue viéndolo
        f.write(texto)
    time.sleep(1.5)  # se relee por fecha de modificación


hoy = datetime.date.today()
LUNES = hoy + datetime.timedelta(days=7 + (7 - hoy.weekday()) % 7)  # un lunes futuro
SABADO, AYER = LUNES + datetime.timedelta(days=5), hoy - datetime.timedelta(days=1)


def iniciar(key, como='N', monto=100, entrega=LUNES):
    vs = [{'name': 'monto', 'type': 'integer', 'value': monto}, {'name': 'fechaEntrega', 'type': 'date', 'value': f'{entrega}T12:00:00Z'},
          {'name': 'grupo', 'value': str(GC)}, {'name': 'asignado', 'value': str(ID['A'])}]
    return call('POST', f'runtime/process-instances?{T}', {'processDefinitionKey': key, 'tenantId': TENANT, 'variables': vs},
                user=U[como], ok=None)


def tarea(key, involucrar=True, **kw):
    st, pi = iniciar(key, **kw)
    assert st < 300, (st, pi)
    t = call('GET', f'runtime/tasks?{T}&processInstanceId={pi["id"]}')[1]['data'][0]['id']
    if involucrar:
        call('PUT', f'enterprise/tasks/{t}/action/involve', {'userId': ID['I']})
    return t


accion = lambda t, que, como, body=None: call('PUT', f'enterprise/tasks/{t}/action/{que}', body, user=U[como], ok=None)
asignar = lambda t, como, a: accion(t, 'assign', como, {'assignee': ID[a]})
msg = lambda r: r.get('message') if isinstance(r, dict) else str(r)[:120]

for r in ROLES:
    ID[r] = usuario(r)
borrar_grupos()  # restos de una ejecución anterior
instaladas = call('GET', 'enterprise/custom/capacidades')[1]
anterior = open(REGLAS, encoding='utf-8').read() if os.path.exists(REGLAS) else None
dep = None
try:
    GC = grupo('Capacitación Compras', 1, ['C', 'M'])
    grupo(SENIOR, 1, ['S'])
    grupo('Capacitación Motor', 0, ['S', 'N'], ['tenant-admin-api'])  # para iniciar con la API del motor como ellos
    for rol, cap in (('TA', 'tenant-admin'), ('AP', 'custom-task-approver'), ('RE', 'custom-task-reassign'), ('SUP', 'custom-task-supervisor')):
        if cap == 'tenant-admin' or cap in instaladas:
            grupo(f'Capacitación {ROLES[rol]}', 0, [rol], [cap])
    dep = deploy(os.path.join(HERE, 'ejemplos', 'solicitudCompra.bpmn20.xml'))

    # las reglas del ejemplo, con el grupo de prueba y compraCola sólo con aprobación restringida
    reglas = json.load(open(os.path.join(HERE, 'ejemplos', 'custom-reglas.json'), encoding='utf-8'))
    reglas['restringirAprobacion'].append('compraCola')
    for v in reglas['validaciones']:
        v['condicion'] = v['condicion'].replace("'Compradores senior'", f"'{SENIOR}'")
    escribir_reglas(json.dumps(reglas, ensure_ascii=False, indent=1))

    print('1. Validaciones al iniciar (solicitudCompra)')
    st, r = iniciar('solicitudCompra', monto=0)
    check(st == 400 and 'mayor a cero' in str(msg(r)), f'monto 0 -> {st} {msg(r)}')
    st, r = iniciar('solicitudCompra', monto=8000)
    check(st == 400 and 'Compradores senior' in str(msg(r)), f'sin relación, monto 8000 -> {st} {msg(r)}')
    check(iniciar('solicitudCompra', como='S', monto=8000)[0] == 201, 'comprador senior, monto 8000 -> 201')
    check(iniciar('solicitudCompra', monto=100)[0] == 201, 'sin relación, monto 100 -> 201')
    st, r = iniciar('compraLibre', entrega=AYER)
    check(st == 400 and 'anterior a hoy' in str(msg(r)), f'"proceso": "*" aplica también a compraLibre: entrega ayer -> {st} {msg(r)}')
    check(iniciar('compraLibre', monto=8000)[0] == 201, 'compraLibre no tiene la regla de montos altos -> 201')

    print('2. Validación al completar (entrega en sábado)')
    st, r = accion(tarea('solicitudCompra', entrega=SABADO), 'complete', 'A')
    check(st == 400 and 'sábado' in str(msg(r)), f'el asignado completa con entrega en sábado -> {st} {msg(r)}')
    check(accion(tarea('solicitudCompra'), 'complete', 'A')[0] == 200, 'con entrega en lunes -> 200')

    print('3. Reasignación restringida (solicitudCompra)')
    for rol in ('I', 'TA'):
        st, r = asignar(tarea('solicitudCompra'), rol, rol)
        check(st == 403 and 'reasignar' in str(msg(r)), f'{ROLES[rol]} se la asigna -> {st} {msg(r)}')
    t = tarea('solicitudCompra')
    s1, s2 = asignar(t, 'A', 'I')[0], accion(t, 'complete', 'I')[0]
    check((s1, s2) == (200, 200), f'el asignado se la pasa al involucrado -> {s1}; el involucrado completa -> {s2}')
    t = tarea('solicitudCompra')
    call('PUT', f'enterprise/tasks/{t}/action/involve', {'userId': ID['RE']})  # la capacidad levanta la regla, no da acceso
    s1, s2 = asignar(t, 'RE', 'I')[0], accion(t, 'complete', 'I')[0]
    check((s1, s2) == (200, 200), f'con custom-task-reassign la reasigna -> {s1}; el nuevo asignado completa -> {s2}')
    if 'custom-group-manager' in instaladas:  # módulo grupos: M queda como jefe del grupo candidato
        call('PUT', f"enterprise/custom/groups/{GC}/manager/{ID['M']}")
        t = tarea('solicitudCompra')
        s1, s2 = asignar(t, 'M', 'M')[0], accion(t, 'complete', 'M')[0]
        check((s1, s2) == (200, 200), f'el jefe del grupo candidato se la asigna -> {s1}; completa -> {s2}')
    if 'custom-task-supervisor' in instaladas:  # módulo supervision
        t = tarea('solicitudCompra')
        s1 = call('PUT', f'enterprise/custom/tasks/{t}/action/assign', {'assignee': ID['I']}, user=U['SUP'], ok=None)[0]
        s2 = accion(t, 'complete', 'I')[0]
        check((s1, s2) == (200, 200), f'el supervisor la reasigna -> {s1}; el nuevo asignado completa -> {s2}')
        t = tarea('solicitudCompra')
        s1 = call('PUT', f'enterprise/custom/tasks/{t}/action/unclaim', user=U['SUP'], ok=None)[0]
        s2, s3 = accion(t, 'claim', 'C')[0], accion(t, 'complete', 'C')[0]
        check((s1, s2, s3) == (200, 200, 200), f'el supervisor la libera -> {s1}; un candidato la reclama -> {s2}; completa -> {s3}')

    print('4. Aprobación restringida sin reasignación restringida (compraCola)')
    t = tarea('compraCola', involucrar=False)
    s1, s2 = accion(t, 'claim', 'C')[0], accion(t, 'complete', 'C')[0]
    check((s1, s2) == (200, 200), f'un candidato la reclama -> {s1}; completa -> {s2}')
    t = tarea('compraCola', involucrar=False)
    s1 = asignar(t, 'TA', 'TA')[0]
    s2, r = accion(t, 'complete', 'TA')
    check(s1 == 200 and s2 == 403, f'tenant-admin se la asigna (permitido) -> {s1}; completa -> {s2} {msg(r)}')
    t = tarea('compraCola', involucrar=False)
    s1, s2 = asignar(t, 'TA', 'AP')[0], accion(t, 'complete', 'AP')[0]
    check((s1, s2) == (200, 200), f'con custom-task-approver: se la asigna otro -> {s1}; completa -> {s2}')

    print('5. Proceso sin reglas (compraLibre): APS como siempre')
    t = tarea('compraLibre')
    s1, s2 = asignar(t, 'I', 'I')[0], accion(t, 'complete', 'I')[0]
    check((s1, s2) == (200, 200), f'el involucrado se la asigna y completa -> {s1}, {s2}')

    print('6. Cambios sin reiniciar')
    escribir_reglas('{ esto no es JSON')
    st = iniciar('solicitudCompra', monto=0)[0]
    check(st == 400, f'archivo con error: se mantienen las reglas anteriores (monto 0 -> {st})')
    escribir_reglas('{}')
    st = iniciar('solicitudCompra', monto=0)[0]
    check(st == 201, f'archivo sin reglas: APS como siempre (monto 0 -> {st})')
finally:
    if anterior is None:
        os.remove(REGLAS)
    else:
        escribir_reglas(anterior)
    if dep:
        undeploy(dep)
    borrar_grupos()
    call('PUT', 'enterprise/admin/users', {'users': list(ID.values()), 'status': 'inactive'})
done()
