"""Módulo integraciones: customCorreo y customAcs no detienen el proceso, y dejan su resultado en una variable.

Con APS_USER / APS_PASS (un administrador). Opcionales:
  APS_SMTP_FALSO=1 : el email.host de APS apunta a un servidor que NO existe (o a uno de pruebas). Sólo entonces se
                     prueba el envío con destinatario, para no mandar correos reales desde la cuenta configurada.
  ACS_URL, ACS_USER, ACS_PASS : para comprobar en ACS el documento publicado y borrar al final la carpeta de prueba
                     (<custom.acs.raiz>/Capacitacion-<número>). ACS_RAIZ si custom.acs.raiz no es APS.
Crea y borra el despliegue de ejemplos/pedidoIntegrado.bpmn20.xml.
"""
import base64, json, os, sys, time, urllib.error, urllib.parse, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', '..', 'herramientas'))
from aps import call, deploy, undeploy, start, tasks, ended, hist_vars, check, done

ACS = os.environ.get('ACS_URL', '').rstrip('/')
RAIZ = os.environ.get('ACS_RAIZ', 'APS')


def acs(method, ruta):
    """(status, json) contra la API REST v1 de ACS."""
    auth = base64.b64encode(f"{os.environ['ACS_USER']}:{os.environ['ACS_PASS']}".encode()).decode()
    req = urllib.request.Request(f'{ACS}/api/-default-/public/alfresco/versions/1/{ruta}', method=method,
                                 headers={'Authorization': 'Basic ' + auth, 'Accept': 'application/json'})
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read()
            return r.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        return e.code, None


def pedido(correo, adjunto=True):
    numero = f'P{int(time.time() * 1000) % 10**9}'
    pi = start('pedidoIntegrado', {'numero': numero, 'monto': 1500, 'correoSolicitante': correo})['id']
    if adjunto:
        call('POST', f'enterprise/process-instances/{pi}/raw-content', files={'file': ('pedido.txt', f'Pedido {numero}'.encode())})
    call('PUT', f"enterprise/tasks/{tasks(pi)[0]['id']}/action/complete")
    return numero, pi, hist_vars(pi)


dep = deploy(os.path.join(HERE, 'ejemplos', 'pedidoIntegrado.bpmn20.xml'))
carpetas = []
try:
    print('1. Sin destinatario y sin documentos')
    numero, pi, v = pedido('', adjunto=False)
    check(ended(pi), 'el proceso terminó')
    check(v.get('correoResultado') == 'SIN DESTINATARIO', f"correoResultado = {v.get('correoResultado')}")
    check(v.get('acsPublicacion') in ('SIN CONTENIDO', 'DESACTIVADO'), f"acsPublicacion = {v.get('acsPublicacion')}")

    print('2. Con destinatario y un documento')
    if os.environ.get('APS_SMTP_FALSO') == '1':
        numero, pi, v = pedido('nadie@capacitacion.test')
        carpetas.append(numero)
        check(ended(pi), 'el proceso terminó aunque el SMTP no responde')
        check(str(v.get('correoResultado')).startswith('ERROR'), f"correoResultado = {str(v.get('correoResultado'))[:90]}")
    else:
        print('  (sin APS_SMTP_FALSO=1 no se envía: se prueba sólo la publicación)')
        numero, pi, v = pedido('')
        carpetas.append(numero)
        check(ended(pi), 'el proceso terminó')
    pub = v.get('acsPublicacion')
    check(pub in ('OK 1', 'DESACTIVADO') or str(pub).startswith('ERROR'), f'acsPublicacion = {pub}')
    if ACS and pub == 'OK 1':
        st, r = acs('GET', f'nodes/-root-/children?relativePath={urllib.parse.quote(f"{RAIZ}/Capacitacion-{numero}")}')
        nombres = [e['entry']['name'] for e in r['list']['entries']] if st == 200 else []
        check('pedido.txt' in nombres, f'en ACS: {RAIZ}/Capacitacion-{numero} -> {nombres or st}')
finally:
    undeploy(dep)
    if ACS:
        for n in carpetas:
            st, r = acs('GET', f'nodes/-root-?relativePath={urllib.parse.quote(f"{RAIZ}/Capacitacion-{n}")}')
            if st == 200:
                acs('DELETE', f"nodes/{r['entry']['id']}?permanent=true")
done()
