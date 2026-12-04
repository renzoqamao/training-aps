"""Módulo supervision: reasignar y liberar tareas con custom-task-supervisor, sin poder completarlas.

Además de APS_USER / APS_PASS (un administrador) necesita APS_TEST_PASS: la clave para los usuarios de prueba
supervisor, ana y bea (@capacitacion.test), que se crean o reutilizan y al final quedan inactivos. Crea y borra los
grupos «Capacitación …» y el despliegue de ejemplos/supervisionDemo.bpmn20.xml. Si el módulo historico está instalado,
comprueba además que el supervisor encuentra las tareas en custom/historic-tasks/query.
"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, deploy, undeploy, start, tasks, check, done

PW = os.environ.get('APS_TEST_PASS') or sys.exit('Define APS_TEST_PASS (clave para los usuarios de prueba).')
MAIL = {n: f'{n}@capacitacion.test' for n in ('supervisor', 'ana', 'bea')}
U = {n: (m, PW) for n, m in MAIL.items()}
ID, grupos = {}, []


def usuario(n):
    found = [u for u in call('GET', f'enterprise/admin/users?tenantId=1&filter={MAIL[n]}')[1]['data'] if u['email'] == MAIL[n]]
    if found:
        call('PUT', 'enterprise/admin/users', {'users': [found[0]['id']], 'status': 'active', 'password': PW})
        return found[0]['id']
    return call('POST', 'enterprise/admin/users', {'email': MAIL[n], 'firstName': n.capitalize(), 'lastName': 'Capacitacion',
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


for n in MAIL:
    ID[n] = usuario(n)
borrar_grupos()  # restos de una ejecución anterior
dep = None
try:
    atencion = grupo('Capacitación Atención', 1, ['ana', 'bea'])
    dep = deploy(os.path.join(HERE, 'ejemplos', 'supervisionDemo.bpmn20.xml'))
    pi = start('supervisionDemo', {'grupo': str(atencion)})['id']
    t = tasks(pi)[0]['id']
    asignar = lambda body: call('PUT', f'enterprise/custom/tasks/{t}/action/assign', body, user=U['supervisor'], ok=None)
    asignado = lambda: tasks(pi)[0].get('assignee')

    print('1. Sin la capacidad')
    check(asignar({'assignee': ID['ana']})[0] == 403, 'supervisor reasigna -> 403')

    print('2. Con custom-task-supervisor (sin participar en la tarea)')
    grupo('Capacitación Supervisores', 0, ['supervisor'], ['custom-task-supervisor'])
    st, r = asignar({'assignee': ID['ana']})
    check(st == 200 and asignado() == str(ID['ana']), f'reasigna a ana -> {st} {r}')
    st, r = call('PUT', f'enterprise/custom/tasks/{t}/action/unclaim', user=U['supervisor'], ok=None)
    check(st == 200 and asignado() is None, f'la libera: vuelve a la cola de Atención -> {st}')
    check(asignar({'assignee': ID['bea']})[0] == 200 and asignado() == str(ID['bea']), 'la reasigna a bea')
    check(asignar({})[0] == 400, 'sin assignee -> 400')
    check(call('PUT', 'enterprise/custom/tasks/no-existe/action/unclaim', user=U['supervisor'], ok=None)[0] == 404, 'tarea inexistente -> 404')

    print('3. Lo que la capacidad NO da')
    st = call('PUT', f'enterprise/tasks/{t}/action/complete', user=U['supervisor'], ok=None)[0]
    check(st == 403 and len(tasks(pi)) == 1, f'completarla con la API pública -> {st}; sigue activa')
    check(call('GET', 'enterprise/admin/users?tenantId=1', user=U['supervisor'], ok=None)[0] == 403, 'no es administrador: /admin/users -> 403')
    check(call('PUT', f'enterprise/tasks/{t}/action/complete', user=U['bea'], ok=None)[0] == 200, 'bea, la asignada, sí la completa')

    print('4. Encontrar las tareas (con el módulo historico)')
    if 'custom-historic-all' in call('GET', 'enterprise/custom/capacidades', user=U['supervisor'])[1]:
        pi2 = start('supervisionDemo', {'grupo': str(atencion)})['id']
        body = {'processInstanceId': pi2, 'finished': False}
        cus = call('POST', 'enterprise/custom/historic-tasks/query', body, user=U['supervisor'], ok=None)
        pub = call('POST', 'enterprise/historic-tasks/query', body, user=U['supervisor'], ok=None)[0]
        check(cus[0] == 200 and cus[1]['total'] == 1 and pub == 403,
              f'custom/historic-tasks/query la encuentra ({cus[0]}, total {cus[1].get("total")}); la pública -> {pub}')
    else:
        print('  (historico no instalado: se omite)')
finally:
    if dep:
        undeploy(dep)
    borrar_grupos()
    call('PUT', 'enterprise/admin/users', {'users': list(ID.values()), 'status': 'inactive'})
done()
