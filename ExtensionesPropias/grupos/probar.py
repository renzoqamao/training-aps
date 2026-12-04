"""Módulo grupos: jefe de grupo con custom-group-manager y el bean customGrupos en el BPMN.

Además de APS_USER / APS_PASS (un administrador) necesita APS_TEST_PASS: la clave para los usuarios de prueba
gestor y miembro (@capacitacion.test), que se crean o reutilizan y al final quedan inactivos. Crea y borra los grupos
«Capacitación …» y el despliegue de ejemplos/gruposDemo.bpmn20.xml.
"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, deploy, undeploy, start, tasks, check, done, T

PW = os.environ.get('APS_TEST_PASS') or sys.exit('Define APS_TEST_PASS (clave para los usuarios de prueba).')
MAIL = {n: f'{n}@capacitacion.test' for n in ('gestor', 'miembro')}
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
    jefe = lambda g, metodo='PUT', **kw: call(metodo, f"enterprise/custom/groups/{g}/manager/{ID['miembro']}", ok=None, **kw)[0]
    manager = lambda g: (call('GET', f'enterprise/admin/groups/{g}')[1].get('manager') or {}).get('id')

    print('1. Jefe de grupo con la capacidad custom-group-manager')
    revisores = grupo('Capacitación Revisores', 1, ['miembro'])
    check(jefe(revisores, user=U['gestor']) == 403, 'gestor sin la capacidad -> 403')
    grupo('Capacitación Gestores', 0, ['gestor'], ['custom-group-manager'])
    check(jefe(revisores, user=U['gestor']) == 200 and manager(revisores) == ID['miembro'],
          'gestor con custom-group-manager pone a miembro como jefe de Revisores -> 200')
    sistema = grupo('Capacitación Sistema', 0)
    check(jefe(sistema, user=U['gestor']) == 400, 'en un grupo de sistema -> 400 (sólo funcionales)')
    check(jefe(999999999, user=U['gestor']) == 404, 'grupo inexistente -> 404')
    check(call('GET', 'enterprise/admin/users?tenantId=1', user=U['gestor'], ok=None)[0] == 403,
          'la capacidad no hace administrador al gestor: /admin/users -> 403')
    check(jefe(revisores, 'DELETE', user=U['gestor']) == 200 and manager(revisores) is None, 'gestor quita el jefe -> 200')
    check(jefe(revisores) == 200 and manager(revisores) == ID['miembro'], 'el administrador de la tenencia también puede (sin la capacidad)')

    print('2. customGrupos: el grupo candidato se busca por nombre al crear la tarea')
    dep = deploy(os.path.join(HERE, 'ejemplos', 'gruposDemo.bpmn20.xml'))
    pi = start('gruposDemo')['id']
    t = tasks(pi)[0]
    links = call('GET', f"runtime/tasks/{t['id']}/identitylinks?{T}")[1]
    check(any(l.get('group') == str(revisores) and l['type'] == 'candidate' for l in links),
          f"«Revisar» queda en la cola de Revisores (id {revisores}), sin escribir el id en el BPMN")
    cola = call('POST', 'enterprise/tasks/query', {'processInstanceId': pi, 'assignment': 'candidate'}, user=U['miembro'])[1]['data']
    check(len(cola) == 1, 'miembro (de Revisores) la ve en su cola')
    for _ in range(2):
        call('DELETE', f'enterprise/admin/groups/{revisores}', ok=None)
    grupos.remove(revisores)
    antes = call('GET', f'runtime/process-instances?{T}&processDefinitionKey=gruposDemo')[1]['total']
    st = call('POST', f'runtime/process-instances?{T}', {'processDefinitionKey': 'gruposDemo', 'tenantId': 'tenant_1'}, ok=None)[0]
    despues = call('GET', f'runtime/process-instances?{T}&processDefinitionKey=gruposDemo')[1]['total']
    check(st >= 400 and despues == antes, f'sin el grupo, iniciar falla (HTTP {st}) y no queda ninguna instancia a medias')
finally:
    if dep:
        undeploy(dep)
    borrar_grupos()
    call('PUT', 'enterprise/admin/users', {'users': list(ID.values()), 'status': 'inactive'})
done()
