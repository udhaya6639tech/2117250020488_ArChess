package com.archess.web;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;
import org.teavm.jso.canvas.CanvasRenderingContext2D;
import org.teavm.jso.canvas.ImageData;
import org.teavm.jso.dom.events.Event;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.html.HTMLCanvasElement;
import org.teavm.jso.dom.html.HTMLDocument;
import org.teavm.jso.dom.html.HTMLElement;
import org.teavm.jso.typedarrays.Float32Array;
import org.teavm.jso.typedarrays.Uint8ClampedArray;

/**
 * TeaVM JSO bindings for HTML5 DOM, Canvas 2D, Fullscreen, AnimationFrame,
 * MediaDevices webcam lifecycle, and MediaPipe Hands 21-landmark detection.
 */
public final class BrowserInterop {

    @JSFunctor
    public interface FrameCallback extends JSObject {
        void onFrame(double timestamp);
    }

    @JSFunctor
    public interface CameraReadyCallback extends JSObject {
        void onReady();
    }

    @JSFunctor
    public interface CameraErrorCallback extends JSObject {
        void onError(String message);
    }

    @JSFunctor
    public interface HandResultsCallback extends JSObject {
        void onResults(boolean detected, Float32Array coords63);
    }

    private BrowserInterop() {
    }

    public static HTMLDocument document() {
        return HTMLDocument.current();
    }

    public static HTMLElement byId(String id) {
        return document().getElementById(id);
    }

    @JSBody(params = {"id"}, script = "return document.getElementById(id);")
    public static native HTMLCanvasElement canvasById(String id);

    @JSBody(params = {"el", "text"}, script = "if (el) el.textContent = text;")
    public static native void setText(HTMLElement el, String text);

    @JSBody(params = {"el", "html"}, script = "if (el) el.innerHTML = html;")
    public static native void setHtml(HTMLElement el, String html);

    @JSBody(params = {"el", "className"}, script = "if (el) el.classList.add(className);")
    public static native void addClass(HTMLElement el, String className);

    @JSBody(params = {"el", "className"}, script = "if (el) el.classList.remove(className);")
    public static native void removeClass(HTMLElement el, String className);

    @JSBody(params = {"el", "disabled"}, script = "if (el) el.disabled = disabled;")
    public static native void setDisabled(HTMLElement el, boolean disabled);

    @JSBody(params = {"el", "event", "listener"}, script = "if (el) el.addEventListener(event, listener);")
    public static native void on(HTMLElement el, String event, EventListener<Event> listener);

    @JSBody(params = {"cb"}, script = "return window.requestAnimationFrame(cb);")
    public static native int requestAnimationFrame(FrameCallback cb);

    @JSBody(params = {"e"}, script = "e.preventDefault();")
    public static native void preventDefault(Event e);

    @JSBody(params = {"e"}, script = "return e.clientX || 0;")
    public static native double clientX(Event e);

    @JSBody(params = {"e"}, script = "return e.clientY || 0;")
    public static native double clientY(Event e);

    @JSBody(params = {"e"}, script = "return e.button || 0;")
    public static native int mouseButton(Event e);

    @JSBody(params = {"e"}, script = "return e.deltaY || 0;")
    public static native double wheelDeltaY(Event e);

    @JSBody(params = {"e"}, script = "return (e.touches && e.touches.length > 0) ? e.touches[0].clientX : ((e.changedTouches && e.changedTouches.length > 0) ? e.changedTouches[0].clientX : 0);")
    public static native double touchX(Event e);

    @JSBody(params = {"e"}, script = "return (e.touches && e.touches.length > 0) ? e.touches[0].clientY : ((e.changedTouches && e.changedTouches.length > 0) ? e.changedTouches[0].clientY : 0);")
    public static native double touchY(Event e);

    @JSBody(params = {"el"}, script = "var r = el.getBoundingClientRect(); return r.left;")
    public static native double rectLeft(HTMLElement el);

    @JSBody(params = {"el"}, script = "var r = el.getBoundingClientRect(); return r.top;")
    public static native double rectTop(HTMLElement el);

    @JSBody(params = {"el"}, script = "var r = el.getBoundingClientRect(); return r.width;")
    public static native double rectWidth(HTMLElement el);

    @JSBody(params = {"el"}, script = "var r = el.getBoundingClientRect(); return r.height;")
    public static native double rectHeight(HTMLElement el);

    @JSBody(params = {"el"}, script = "if (!document.fullscreenElement) { if (el.requestFullscreen) el.requestFullscreen(); } else { if (document.exitFullscreen) document.exitFullscreen(); }")
    public static native void toggleFullscreen(HTMLElement el);

    @JSBody(params = {"canvas"}, script = "return canvas.getContext('2d');")
    public static native CanvasRenderingContext2D getContext2D(HTMLCanvasElement canvas);

    @JSBody(params = {"ctx", "w", "h"}, script = "return ctx.createImageData(w, h);")
    public static native ImageData createImageData(CanvasRenderingContext2D ctx, int w, int h);

    @JSBody(params = {"img"}, script = "return img.data;")
    public static native Uint8ClampedArray imageDataBytes(ImageData img);

    @JSBody(params = {"videoId", "onReady", "onError"}, script =
            "var video = document.getElementById(videoId);" +
            "if (!video) { onError('Video element not found.'); return; }" +
            "if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {" +
            "  onError('Camera API unavailable (HTTPS or localhost required).');" +
            "  return;" +
            "}" +
            "if (video.srcObject) {" +
            "  var oldTracks = video.srcObject.getTracks();" +
            "  for (var i = 0; i < oldTracks.length; i++) oldTracks[i].stop();" +
            "  video.srcObject = null;" +
            "}" +
            "navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } }, audio: false })" +
            ".then(function(stream) {" +
            "  var fired = false;" +
            "  video.srcObject = stream;" +
            "  var checkReady = function() {" +
            "    if (fired) return;" +
            "    if (video.readyState >= 2 && video.videoWidth > 0 && video.videoHeight > 0) {" +
            "      fired = true;" +
            "      video.onloadedmetadata = null;" +
            "      video.oncanplay = null;" +
            "      onReady();" +
            "    }" +
            "  };" +
            "  video.onloadedmetadata = function() {" +
            "    var p = video.play();" +
            "    if (p && p.then) { p.then(checkReady).catch(function(e) { onError('Video playback failed: ' + (e && e.message ? e.message : e)); }); }" +
            "    else { checkReady(); }" +
            "  };" +
            "  video.oncanplay = checkReady;" +
            "})" +
            ".catch(function(err) {" +
            "  onError(err && err.message ? err.message : 'Camera permission denied or no webcam found.');" +
            "});")
    public static native void startWebcam(String videoId, CameraReadyCallback onReady, CameraErrorCallback onError);

    @JSBody(params = {"videoId"}, script =
            "var video = document.getElementById(videoId);" +
            "if (video) {" +
            "  video.onloadedmetadata = null;" +
            "  video.oncanplay = null;" +
            "  if (video.srcObject) {" +
            "    var tracks = video.srcObject.getTracks();" +
            "    for (var i = 0; i < tracks.length; i++) tracks[i].stop();" +
            "    video.srcObject = null;" +
            "  }" +
            "}")
    public static native void stopWebcam(String videoId);

    @JSBody(params = {"videoId"}, script =
            "var v = document.getElementById(videoId);" +
            "return !!(v && v.srcObject && !v.paused && v.readyState >= 2 && v.videoWidth > 0 && v.videoHeight > 0);")
    public static native boolean isVideoReady(String videoId);

    @JSBody(params = {"ctx", "videoId", "w", "h"}, script =
            "var v = document.getElementById(videoId);" +
            "if (!v || v.readyState < 2 || v.videoWidth <= 0) return false;" +
            "ctx.save();" +
            "ctx.translate(w, 0);" +
            "ctx.scale(-1, 1);" +
            "ctx.drawImage(v, 0, 0, w, h);" +
            "ctx.restore();" +
            "return true;")
    public static native boolean drawMirroredVideo(CanvasRenderingContext2D ctx, String videoId, int w, int h);

    @JSBody(script = "return typeof window.Hands === 'function';")
    public static native boolean isMediaPipeLoaded();

    @JSBody(params = {"onResultsCb", "onErrorCb"}, script =
            "if (window.__arChessHands) return true;" +
            "if (typeof window.Hands !== 'function') {" +
            "  onErrorCb('MediaPipe Hands library failed to load from CDN.');" +
            "  return false;" +
            "}" +
            "try {" +
            "  var hands = new window.Hands({" +
            "    locateFile: function(file) { return 'https://cdn.jsdelivr.net/npm/@mediapipe/hands/' + file; }" +
            "  });" +
            "  hands.setOptions({" +
            "    maxNumHands: 1," +
            "    modelComplexity: 0," +
            "    minDetectionConfidence: 0.6," +
            "    minTrackingConfidence: 0.55" +
            "  });" +
            "  var coordsBuf = new Float32Array(63);" +
            "  hands.onResults(function(res) {" +
            "    if (res && res.multiHandLandmarks && res.multiHandLandmarks.length > 0) {" +
            "      var lm = res.multiHandLandmarks[0];" +
            "      for (var i = 0; i < 21; i++) {" +
            "        coordsBuf[i * 3] = 1.0 - lm[i].x;" +
            "        coordsBuf[i * 3 + 1] = lm[i].y;" +
            "        coordsBuf[i * 3 + 2] = lm[i].z || 0;" +
            "      }" +
            "      onResultsCb(true, coordsBuf);" +
            "    } else {" +
            "      onResultsCb(false, coordsBuf);" +
            "    }" +
            "  });" +
            "  window.__arChessHands = hands;" +
            "  return true;" +
            "} catch (e) {" +
            "  onErrorCb('MediaPipe init error: ' + (e && e.message ? e.message : e));" +
            "  return false;" +
            "}")
    public static native boolean initMediaPipeHands(HandResultsCallback onResultsCb, CameraErrorCallback onErrorCb);

    @JSBody(params = {"videoId", "onDone", "onError"}, script =
            "var v = document.getElementById(videoId);" +
            "var hands = window.__arChessHands;" +
            "if (!hands || !v || v.readyState < 2 || v.videoWidth <= 0) { onDone(); return; }" +
            "hands.send({ image: v }).then(function() { onDone(); }).catch(function(e) {" +
            "  onDone();" +
            "  onError('Hand tracking frame error: ' + (e && e.message ? e.message : e));" +
            "});")
    public static native void sendVideoToMediaPipe(String videoId, CameraReadyCallback onDone, CameraErrorCallback onError);
}
