#pragma once

#include <QQuickFramebufferObject>
#include <QVariantList>
#include <QVariantMap>
#include <QUrl>
#include <memory>

struct MpvSession;

class Player : public QQuickFramebufferObject {
    Q_OBJECT
    Q_PROPERTY(QVariantMap streamInfo READ streamInfo NOTIFY streamInfoChanged)
    Q_PROPERTY(double position READ position NOTIFY playbackChanged)
    Q_PROPERTY(double duration READ duration NOTIFY playbackChanged)
    Q_PROPERTY(double buffered READ buffered NOTIFY playbackChanged)
    Q_PROPERTY(bool paused READ paused NOTIFY playbackChanged)
    Q_PROPERTY(bool ready READ ready NOTIFY playbackChanged)
    Q_PROPERTY(bool waiting READ waiting NOTIFY playbackChanged)
    Q_PROPERTY(QString engineError READ engineError CONSTANT)
    Q_PROPERTY(bool subtitles READ subtitles NOTIFY playbackChanged)
    Q_PROPERTY(double volume READ volume NOTIFY playbackChanged)
    Q_PROPERTY(double speed READ speed NOTIFY playbackChanged)
public:
    explicit Player(QQuickItem *parent = nullptr);
    ~Player() override;
    Renderer *createRenderer() const override;

    QVariantMap streamInfo() const { return details; }
    double position() const { return seconds; }
    double duration() const { return length; }
    double buffered() const { return ahead; }
    bool paused() const { return isPaused; }
    bool ready() const { return isReady; }
    bool waiting() const { return isWaiting; }
    const QString &engineError() const { return startupError; }
    bool subtitles() const { return subtitlesOn; }
    double volume() const { return level; }
    double speed() const { return playbackSpeed; }

    Q_INVOKABLE void load(const QString &url, const QString &referer, double start, bool paused,
                          const QVariantList &subs);
    Q_INVOKABLE void stop();
    Q_INVOKABLE void toggle();
    Q_INVOKABLE void setPaused(bool paused);
    Q_INVOKABLE void setAuxiliary(const QString &mode);
    Q_INVOKABLE void seek(double value);
    Q_INVOKABLE void setVolume(double value);
    Q_INVOKABLE void setSpeed(double value);
    Q_INVOKABLE void toggleSubtitles();
    Q_INVOKABLE void nextSubtitle();
    Q_INVOKABLE void nextAudio();
    Q_INVOKABLE void addSubtitle(const QUrl &file);
    Q_INVOKABLE void setSubtitleScale(int percent);
    Q_INVOKABLE void setSubtitlePosition(int percent);
    Q_INVOKABLE void setSubtitleDelay(double seconds);
    Q_INVOKABLE void setAudioDelay(double seconds);
    Q_INVOKABLE void setAspect(const QString &aspect);
    Q_INVOKABLE void setRotation(int degrees);
    Q_INVOKABLE void setCache(int seconds);
    Q_INVOKABLE void stepFrame(bool backwards);
    Q_INVOKABLE void capture(const QUrl &file);
    Q_INVOKABLE void requestPreview(int ticket);
    Q_INVOKABLE void setFill(bool fill);
    Q_INVOKABLE void setPicture(int brightness, int contrast, int saturation);
signals:
    void playbackChanged();
    void streamInfoChanged();
    void failed(QString error);
    void ended();
    void previewAvailable(int ticket, QString image);
private:
    void events();
    void rendererReady();
    void command(const QList<QByteArray> &values, quint64 reply = 0);
    void property(const char *name, const QByteArray &value);
    static void eventWake(void *context);
    std::shared_ptr<MpvSession> session;
    QString startupError;
    double seconds = 0, length = 0, ahead = 0, level = 80, playbackSpeed = 1;
    bool isPaused = false, isReady = false, isWaiting = false, subtitlesOn = true, hasRequest = false;
    qint64 entry = -1;
    bool fileLoaded = false;
    QVariantList pendingSubs;
    QVariantMap details;
    QString pendingUrl, pendingReferer;
    bool hasVideoRenderer = false;
    friend class VideoRenderer;
};
