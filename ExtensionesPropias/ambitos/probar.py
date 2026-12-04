"""Módulo ambitos: la sección "ambitos" de custom-reglas.json recorta lo que ven custom-historic-all y
custom-task-supervisor. Necesita desplegados comun, historico, reglas y ambitos (y supervision para la parte 3).

Además de APS_USER / APS_PASS (un administrador) necesita:
  APS_TEST_PASS : clave para los usuarios de prueba ambitos.*@capacitacion.test (se crean o reutilizan; quedan inactivos)
  APS_REGLAS    : ruta LOCAL del custom-reglas.json que lee el servidor. La prueba escribe ahí el de ejemplos/ y al
                  final deja lo que había.
Crea y borra los grupos «Capacitación …» y el despliegue de ejemplos/pedidoRegional.bpmn20.xml.
"""
import json, os, sys, time
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, deploy, undeploy, start, tasks, check, done

PW = os.environ.get('APS_TEST_PASS') or sys.exit('Define APS_TEST_PASS (clave para los usuarios de prueba).')
REGLAS = os.environ.get('APS_REGLAS') or sys.exit('Define APS_REGLAS (ruta local del custom-reglas.json del servidor).')
MAIL = {n: f'ambitos.{n}@capacitacion.test' for n in ('consultor', 'supervisor')}
U = {n: (m, PW) for n, m in MAIL.items()}
ID, grupos = {}, []


def usuario(n):
    found = [u for u in call('GET', f'enterprise/admin/users?tenantId=1&filter={MAIL[n]}')[1]['data'] if u['email'] == MAIL[n]]
    if found:
        call('PUT', 'enterprise/admin/users', {'users': [found[0]['id']], 'status': 'active', 'password': PW})
        return found[0]['id']
    return call('POST', 'enterprise/admin/users', {'email': MAIL[n], 'firstName': n.capitalize(), 'lastName': 'Ambitos',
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
    for g in grupos:
        for _ in range(2):
            call('DELETE', f'enterprise/admin/groups/{g}', ok=None)
    grupos.clear()


def escribir_reglas(texto):
    with open(REGLAS, 'w', encoding='utf-8') as f:  # sobre el mismo archivo: un volumen de un archivo sigue viéndolo
        f.write(texto)
    time.sleep(1.5)


def visibles(quien):
    body = {'processDefinitionKey': 'pedidoRegional', 'size': 50}
    p = {x['id'] for x in call('POST', 'enterprise/custom/historic-process-instances/query', body, user=U.get(quien))[1]['data']}
    t = {x['processInstanceId'] for x in call('POST', 'enterprise/custom/historic-tasks/query', body, user=U.get(quien))[1]['data']}
    nombre = lambda ids: sorted(r for r, pi in PI.items() if pi in ids)
    return nombre(p), nombre(t)


for n in MAIL:
    ID[n] = usuario(n)
borrar_grupos()
instaladas = call('GET', 'enterprise/custom/capacidades')[1]
anterior = open(REGLAS, encoding='utf-8').read() if os.path.exists(REGLAS) else None
dep = None
try:
    cola = grupo('Capacitación Pedidos', 1)
    norte = grupo('Capacitación Supervisores Norte', 1, ['consultor', 'supervisor'])
    grupo('Capacitación Consulta', 0, ['consultor'], ['custom-historic-all'])
    if 'custom-task-supervisor' in instaladas:
        grupo('Capacitación Supervisión', 0, ['supervisor'], ['custom-task-supervisor'])
    dep = deploy(os.path.join(HERE, 'ejemplos', 'pedidoRegional.bpmn20.xml'))
    PI = {r: start('pedidoRegional', {'region': r, 'grupo': str(cola)})['id'] for r in ('NORTE', 'SUR')}

    print('1. Sin ámbitos: la capacidad ve todo')
    escribir_reglas('{}')
    check(visibles('consultor') == (['NORTE', 'SUR'], ['NORTE', 'SUR']), f'consultor (custom-historic-all) ve {visibles("consultor")}')

    print('2. Con ámbitos (ejemplos/custom-reglas.json, grupos con el prefijo «Capacitación»)')
    reglas = json.load(open(os.path.join(HERE, 'ejemplos', 'custom-reglas.json'), encoding='utf-8'))
    for a in reglas['ambitos']:
        a['grupo'] = 'Capacitación ' + a['grupo']
    escribir_reglas(json.dumps(reglas, ensure_ascii=False))
    check(visibles('consultor') == (['NORTE'], ['NORTE']), f'consultor en Supervisores Norte: procesos y tareas {visibles("consultor")}')
    check(visibles(None) == (['NORTE', 'SUR'], ['NORTE', 'SUR']), f'el administrador no se recorta: {visibles(None)}')
    sur = grupo('Capacitación Supervisores Sur', 1, ['consultor'])
    check(visibles('consultor') == (['NORTE', 'SUR'], ['NORTE', 'SUR']), f'también en Supervisores Sur: los ámbitos se suman {visibles("consultor")}')
    for _ in range(2):
        call('DELETE', f'enterprise/admin/groups/{sur}', ok=None)
    grupos.remove(sur)

    print('3. Supervisión dentro y fuera del ámbito (módulo supervision)')
    if 'custom-task-supervisor' in instaladas:
        t = {r: tasks(pi)[0]['id'] for r, pi in PI.items()}
        asignar = lambda r: call('PUT', f'enterprise/custom/tasks/{t[r]}/action/assign', {'assignee': ID['supervisor']},
                                 user=U['supervisor'], ok=None)[0]
        check(asignar('NORTE') == 200, 'reasigna la tarea de NORTE -> 200')
        check(asignar('SUR') == 404, 'la de SUR -> 404, como si no existiera')
    else:
        print('  (supervision no instalado: se omite)')

    print('4. Ámbito mal escrito: error, no visibilidad abierta')
    escribir_reglas(json.dumps({'ambitos': [{'grupo': 'Capacitación Supervisores Norte', 'variable': 'region', 'valores': 'NORTE'}]}))
    st = call('POST', 'enterprise/custom/historic-process-instances/query', {'processDefinitionKey': 'pedidoRegional'},
              user=U['consultor'], ok=None)[0]
    check(st >= 400, f'"valores" sin corchetes -> HTTP {st}')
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
