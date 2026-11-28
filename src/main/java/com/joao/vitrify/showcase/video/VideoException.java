package com.joao.vitrify.showcase.video;

/** Falha na geração do vídeo. A mensagem vai para video_error e aparece na tela. */
public class VideoException extends RuntimeException {

    public VideoException(String message) {
        super(message);
    }

    public VideoException(String message, Throwable cause) {
        super(message, cause);
    }
}
