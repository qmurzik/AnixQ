#include "player.hpp"

#include <QCoreApplication>
#include <QBuffer>
#include <QImage>
#include <QLibrary>
#include <QOpenGLContext>
#include <QOpenGLFunctions>
#include <QOpenGLFramebufferObject>
#include <QPointer>
#include <QQuickOpenGLUtils>
#include <QThread>
#include <QUrl>

#include <mpv/client.h>
#include <mpv/render_gl.h>
#include <algorithm>
#include <cmath>
#include <utility>

struct MpvSession {
    QLibrary library;
    mpv_handle *handle = nullptr;
    #define API(member) decltype(&mpv_##member) member = nullptr;
    API(create) API(initialize) API(terminate_destroy) API(set_option_string)
    API(set_property_string) API(observe_property) API(wait_event) API(command_async)
    API(set_wakeup_callback) API(error_string) API(render_context_create)
    API(render_context_set_update_callback) API(render_context_render) API(render_context_free)
    #undef API

    bool open() {
#ifdef Q_OS_WIN
        library.setFileName(QCoreApplication::applicationDirPath() + "/libmpv-2.dll");
#else
        library.setFileNameAndVersion("libmpv", 2);
#endif
        if (!library.load()) return false;
        #define LOAD(member) member = reinterpret_cast<decltype(member)>(library.resolve("mpv_" #member)); if (!member) return false;
        LOAD(create) LOAD(initialize) LOAD(terminate_destroy) LOAD(set_option_string)
        LOAD(set_property_string) LOAD(observe_property) LOAD(wait_event) LOAD(command_async)
        LOAD(set_wakeup_callback) LOAD(error_string) LOAD(render_context_create)
        LOAD(render_context_set_update_callback) LOAD(render_context_render) LOAD(render_context_free)
        #undef LOAD
        handle = create();
        if (!handle) return false;
        const QPair<const char *, const char *> options[] = {
            {"vo", "libmpv"}, {"hwdec", "auto-safe"}, {"config", "no"}, {"load-scripts", "no"},
            {"osc", "no"}, {"input-default-bindings", "no"}, {"input-vo-keyboard", "no"},
            {"idle", "yes"}, {"keep-open", "yes"}, {"cache", "yes"}, {"network-timeout", "10"},
            {"demuxer-readahead-secs", "18"}, {"volume-max", "100"}, {"ytdl", "no"},
            // Match the user agent used by the Rust mirror probe.
            {"user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"}
        };
        for (const auto &option : options) set_option_string(handle, option.first, option.second);
        return initialize(handle) >= 0;
    }
    ~MpvSession() { if (handle) terminate_destroy(handle); }
};

class VideoRenderer final : public QQuickFramebufferObject::Renderer {
public:
    ~VideoRenderer() override {
        if (context) {
            session->render_context_set_update_callback(context, nullptr, nullptr);
            session->render_context_free(context);
        }
    }
    void synchronize(QQuickFramebufferObject *item) override {
        auto player = static_cast<Player *>(item);
        if (!session) { session = player->session; owner = player; }
    }
    QOpenGLFramebufferObject *createFramebufferObject(const QSize &size) override {
        return new QOpenGLFramebufferObject(size);
    }
    void render() override {
        QQuickOpenGLUtils::resetOpenGLState();
        if (!context && session && session->handle && !initialized) {
            initialized = true;
            mpv_opengl_init_params gl{ [](void *, const char *name) -> void * {
                auto *openGL = QOpenGLContext::currentContext();
                return openGL ? reinterpret_cast<void *>(openGL->getProcAddress(name)) : nullptr;
            }, nullptr };
            mpv_render_param parameters[] = {
                {MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_OPENGL)},
                {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &gl}, {MPV_RENDER_PARAM_INVALID, nullptr}
            };
            const int result = session->render_context_create(&context, session->handle, parameters);
            if (result >= 0) {
                session->render_context_set_update_callback(context, [](void *p) {
                    auto *renderer = static_cast<VideoRenderer *>(p);
                    const auto item = renderer->owner;
                    if (item) QMetaObject::invokeMethod(item, [item] { if (item) item->update(); }, Qt::QueuedConnection);
                }, this);
                if (owner) {
                    const auto item = owner;
                    QMetaObject::invokeMethod(item, [item] { if (item) item->rendererReady(); }, Qt::QueuedConnection);
                }
            } else if (owner) {
                const auto item = owner;
                QMetaObject::invokeMethod(item, [item] { if (item) emit item->failed("Не удалось настроить видеорендер OpenGL."); }, Qt::QueuedConnection);
            }
        }
        if (context) {
            auto *frame = framebufferObject();
            mpv_opengl_fbo gpu{int(frame->handle()), frame->width(), frame->height(), 0};
            int flip = 0;
            mpv_render_param parameters[] = {
                {MPV_RENDER_PARAM_OPENGL_FBO, &gpu}, {MPV_RENDER_PARAM_FLIP_Y, &flip},
                {MPV_RENDER_PARAM_INVALID, nullptr}
            };
            session->render_context_render(context, parameters);
        } else if (auto *gl = QOpenGLContext::currentContext()) {
            auto *f = gl->functions();
            f->glClearColor(0, 0, 0, 1);
            f->glClear(GL_COLOR_BUFFER_BIT);
        }
        QQuickOpenGLUtils::resetOpenGLState();
    }
private:
    std::shared_ptr<MpvSession> session;
    QPointer<Player> owner;
    mpv_render_context *context = nullptr;
    bool initialized = false;
};

Player::Player(QQuickItem *parent) : QQuickFramebufferObject(parent), session(std::make_shared<MpvSession>()) {
    if (!session->open()) {
        startupError = "Не удалось загрузить libmpv. Проверьте комплект приложения.";
        session.reset();
        return;
    }
    session->set_wakeup_callback(session->handle, &Player::eventWake, this);
    struct Watched { const char *name; mpv_format format; };
    const Watched properties[] = {{"time-pos", MPV_FORMAT_DOUBLE}, {"duration", MPV_FORMAT_DOUBLE},
        {"demuxer-cache-time", MPV_FORMAT_DOUBLE}, {"pause", MPV_FORMAT_FLAG},
        {"paused-for-cache", MPV_FORMAT_FLAG}, {"sub-visibility", MPV_FORMAT_FLAG},
        {"width", MPV_FORMAT_INT64}, {"height", MPV_FORMAT_INT64}, {"container-fps", MPV_FORMAT_DOUBLE},
        {"video-codec", MPV_FORMAT_STRING}, {"audio-codec-name", MPV_FORMAT_STRING}, {"hwdec-current", MPV_FORMAT_STRING}};
    for (const auto &p : properties) session->observe_property(session->handle, 0, p.name, p.format);
}

Player::~Player() {
    if (session) session->set_wakeup_callback(session->handle, nullptr, nullptr);
}

QQuickFramebufferObject::Renderer *Player::createRenderer() const { return new VideoRenderer; }

void Player::eventWake(void *context) {
    auto *player = static_cast<Player *>(context);
    QMetaObject::invokeMethod(player, &Player::events, Qt::QueuedConnection);
}

void Player::command(const QList<QByteArray> &values, quint64 reply) {
    if (!session) return;
    QList<const char *> ptr;
    for (const auto &value : values) ptr.append(value.constData());
    ptr.append(nullptr);
    session->command_async(session->handle, reply, ptr.data());
}
void Player::property(const char *name, const QByteArray &value) {
    command({"set", name, value});
}

void Player::load(const QString &url, const QString &referer, double start, bool paused, const QVariantList &subs) {
    if (!session) { emit failed(startupError); return; }
    const QUrl link(url);
    if (!link.isValid() || (link.scheme() != "https" && link.scheme() != "file")) {
        emit failed("Видеосервер передал неподдерживаемый адрес.");
        return;
    }
    pendingSubs = subs;
    details.clear();
    emit streamInfoChanged();
    isReady = false;
    isWaiting = true;
    isPaused = paused;
    seconds = std::isfinite(start) ? std::max(0.0, start) : 0.0;
    length = ahead = 0;
    entry = -1;
    fileLoaded = false;
    hasRequest = true;
    pendingUrl = url;
    pendingReferer = referer;
    if (hasVideoRenderer) rendererReady();
    emit playbackChanged();
}

void Player::rendererReady() {
    hasVideoRenderer = true;
    if (!hasRequest || pendingUrl.isEmpty()) return;
    const auto url = QUrl(std::exchange(pendingUrl, {}));
    property("options/referrer", pendingReferer.toUtf8());
    property("pause", isPaused ? "yes" : "no");
    // Open at the requested time inside the demuxer rather than seeking immediately after FILE_LOADED.
    command({"loadfile", url.toEncoded(), "replace", "-1", "start=" + QByteArray::number(seconds,'f',3)});
    emit playbackChanged();
}

void Player::stop() {
    hasRequest = false; isReady = isWaiting = fileLoaded = false; entry = -1;
    pendingUrl.clear();
    command({"stop"});
    emit playbackChanged();
}
void Player::toggle() {
    if (!isReady) return;
    setPaused(!isPaused);
}
void Player::setPaused(bool paused) {
    property("pause", paused ? "yes" : "no");
}
void Player::setAuxiliary(const QString &mode) {
    const bool thumbnail = mode == "preview";
    property("aid", thumbnail ? "no" : "auto");
    property("vid", thumbnail ? "auto" : "no");
    property("demuxer-readahead-secs", "2");
    property("demuxer-max-bytes", "12582912");
    property("demuxer-max-back-bytes", "4194304");
}
void Player::seek(double value) {
    if (isReady && std::isfinite(value))
        command({"seek", QByteArray::number(std::clamp(value,0.0,length),'f',3), "absolute+exact"});
}
void Player::setVolume(double value) {
    if (!std::isfinite(value)) return;
    level = std::clamp(value, 0.0, 100.0);
    property("volume", QByteArray::number(level));
    emit playbackChanged();
}
void Player::setSpeed(double value) {
    if (!std::isfinite(value)) return;
    playbackSpeed = std::clamp(value, 0.25, 4.0);
    property("speed", QByteArray::number(playbackSpeed));
    emit playbackChanged();
}
void Player::toggleSubtitles() { property("sub-visibility", subtitlesOn ? "no" : "yes"); }
void Player::nextSubtitle() { command({"cycle", "sid"}); }
void Player::nextAudio() { command({"cycle","aid"}); }
void Player::addSubtitle(const QUrl &file) {
    if (isReady && file.isLocalFile()) command({"sub-add",file.toLocalFile().toUtf8(),"select"});
}
void Player::setSubtitleScale(int percent) {
    property("sub-scale",QByteArray::number(std::clamp(percent,50,175)/100.0));
}
void Player::setSubtitlePosition(int percent) {
    property("sub-pos",QByteArray::number(std::clamp(percent,0,100)));
}
void Player::setSubtitleDelay(double seconds) {
    property("sub-delay",QByteArray::number(std::clamp(seconds,-10.0,10.0)));
}
void Player::setAudioDelay(double seconds) {
    property("audio-delay",QByteArray::number(std::clamp(seconds,-5.0,5.0)));
}
void Player::setAspect(const QString &aspect) {
    if (aspect == "-1" || aspect == "4:3" || aspect == "16:9" || aspect == "21:9") {
        property("video-aspect-override",aspect.toUtf8());
    }
}
void Player::setRotation(int degrees) {
    if (degrees >= 0 && degrees < 360 && degrees%90 == 0) property("video-rotate",QByteArray::number(degrees));
}
void Player::setCache(int seconds) {
    property("demuxer-readahead-secs",QByteArray::number(std::clamp(seconds,8,35)));
}
void Player::stepFrame(bool backwards) {
    if (isReady) command({backwards ? "frame-back-step" : "frame-step"});
}
void Player::capture(const QUrl &file) {
    if (isReady && file.isLocalFile()) command({"screenshot-to-file",file.toLocalFile().toUtf8(),"video"});
}
void Player::requestPreview(int ticket) {
    if (isReady && ticket > 0) command({"screenshot-raw", "video"}, quint64(ticket));
}

static QString previewImage(const mpv_node &result) {
    if (result.format != MPV_FORMAT_NODE_MAP || !result.u.list) return {};
    const auto *fields = result.u.list;
    qint64 width = 0, height = 0, stride = 0;
    const mpv_byte_array *pixels = nullptr;
    QByteArray format;
    for (int i = 0; i < fields->num; ++i) {
        const QByteArray key(fields->keys[i]);
        const auto &value = fields->values[i];
        if (value.format == MPV_FORMAT_INT64) {
            if (key == "w") width = value.u.int64;
            else if (key == "h") height = value.u.int64;
            else if (key == "stride") stride = value.u.int64;
        } else if (key == "format" && value.format == MPV_FORMAT_STRING) format = value.u.string;
        else if (key == "data" && value.format == MPV_FORMAT_BYTE_ARRAY) pixels = value.u.ba;
    }
    if (!pixels || !pixels->data || width < 1 || height < 1 || width > 16384 || height > 16384
        || stride < width*4 || stride > 262144 || quint64(stride*height) > pixels->size
        || (format != "bgr0" && format != "bgra")) return {};
    const QImage frame(static_cast<const uchar *>(pixels->data), int(width), int(height), stride, QImage::Format_RGB32);
    QByteArray bytes;
    QBuffer buffer(&bytes);
    buffer.open(QIODevice::WriteOnly);
    if (!frame.scaled(176, 100, Qt::KeepAspectRatio, Qt::FastTransformation).save(&buffer, "JPEG", 78)) return {};
    return "data:image/jpeg;base64," + QString::fromLatin1(bytes.toBase64());
}
void Player::setFill(bool fill) { property("panscan", fill ? "1" : "0"); }
void Player::setPicture(int brightness, int contrast, int saturation) {
    property("brightness", QByteArray::number(std::clamp(brightness,-100,100)));
    property("contrast", QByteArray::number(std::clamp(contrast,-100,100)));
    property("saturation", QByteArray::number(std::clamp(saturation,-100,100)));
}

void Player::events() {
    if (!session) return;
    while (auto event = session->wait_event(session->handle,0)) {
        if (event->event_id == MPV_EVENT_NONE) break;
        if (event->event_id == MPV_EVENT_START_FILE && hasRequest) {
            entry = static_cast<mpv_event_start_file *>(event->data)->playlist_entry_id;
        } else if (event->event_id == MPV_EVENT_FILE_LOADED && hasRequest && entry >= 0) {
            fileLoaded = true;
            for (const auto &item : pendingSubs) {
                const auto sub = item.toMap();
                command({"sub-add", sub.value("url").toString().toUtf8(), "auto", sub.value("name").toString().toUtf8()});
            }
        } else if (event->event_id == MPV_EVENT_PLAYBACK_RESTART && hasRequest && fileLoaded && !isReady) {
            isReady = true;
            isWaiting = false;
            emit playbackChanged();
        } else if (event->event_id == MPV_EVENT_END_FILE && hasRequest) {
            const auto *endedFile = static_cast<mpv_event_end_file *>(event->data);
            if (endedFile->playlist_entry_id != entry) continue;
            if (endedFile->reason == MPV_END_FILE_REASON_ERROR) {
                hasRequest = false; isWaiting = isReady = false;
                emit playbackChanged();
                emit failed(QString::fromUtf8(session->error_string(endedFile->error)));
            } else if (endedFile->reason == MPV_END_FILE_REASON_EOF) {
                emit ended();
            }
        } else if (event->event_id == MPV_EVENT_COMMAND_REPLY && event->reply_userdata > 0) {
            const auto *reply = static_cast<mpv_event_command *>(event->data);
            emit previewAvailable(int(event->reply_userdata), event->error < 0 || !reply ? QString{} : previewImage(reply->result));
        } else if (event->event_id == MPV_EVENT_PROPERTY_CHANGE) {
            auto *data = static_cast<mpv_event_property *>(event->data);
            if (!data) continue;
            const QByteArray name(data->name);
            const bool descriptive = name == "width" || name == "height" || name == "container-fps" ||
                name == "video-codec" || name == "audio-codec-name" || name == "hwdec-current";
            if (descriptive) {
                QVariant value;
                if (data->data && hasRequest) {
                    if (data->format == MPV_FORMAT_INT64) value = QVariant::fromValue(*static_cast<int64_t *>(data->data));
                    if (data->format == MPV_FORMAT_DOUBLE) value = *static_cast<double *>(data->data);
                    if (data->format == MPV_FORMAT_STRING)
                        value = QString::fromUtf8(*static_cast<char **>(data->data));
                }
                if (value.isValid()) details.insert(QString::fromLatin1(name),value);
                else details.remove(QString::fromLatin1(name));
                emit streamInfoChanged();
                continue;
            }
            if (!data->data) continue;
            if (data->format == MPV_FORMAT_DOUBLE && hasRequest) {
                const auto value = *static_cast<double *>(data->data);
                if (name == "time-pos" && isReady) seconds = value;
                else if (name == "duration") length = value;
                else if (name == "demuxer-cache-time") ahead = value;
            } else if (data->format == MPV_FORMAT_FLAG) {
                const auto value = *static_cast<int *>(data->data) != 0;
                if (name == "pause") isPaused = value;
                else if (name == "paused-for-cache" && isReady) isWaiting = value;
                else if (name == "sub-visibility") subtitlesOn = value;
            }
            emit playbackChanged();
        }
    }
}
