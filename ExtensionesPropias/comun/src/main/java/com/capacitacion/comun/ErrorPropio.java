package com.capacitacion.comun;

/**
 * Error con un código HTTP y un mensaje para quien llama. APS responde sus propios errores sin el texto
 * («For security reasons the stack trace is no longer displayed…») y el motor envuelve las excepciones de los
 * listeners en un 500 genérico; {@code ErrorPropioResolver} busca esta excepción en la cadena de causas y responde su
 * código y su mensaje.
 */
public class ErrorPropio extends RuntimeException {

    public static final int INVALIDO = 400;   // datos que no cumplen una regla
    public static final int PROHIBIDO = 403;  // falta un permiso
    public static final int NO_ENCONTRADO = 404;

    private final int status;

    public ErrorPropio(int status, String mensaje) {
        super(mensaje);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
