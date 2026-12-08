#pragma once

#include <QCryptographicHash>
#include <QNetworkAccessManager>
#include <QObject>
#include <QSaveFile>
#include <QUrl>

#include <memory>

class Updater final : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString status READ status NOTIFY changed)
    Q_PROPERTY(QString availableVersion READ availableVersion NOTIFY changed)
    Q_PROPERTY(bool busy READ busy NOTIFY changed)
    Q_PROPERTY(double progress READ progress NOTIFY changed)
    Q_PROPERTY(bool supported READ supported CONSTANT)
public:
    explicit Updater(QObject *parent = nullptr);
    QString status() const { return message; }
    QString availableVersion() const { return version; }
    bool busy() const { return active; }
    double progress() const { return fraction; }
    bool supported() const;
    Q_INVOKABLE void check();
    Q_INVOKABLE void install();
signals:
    void changed();
private:
    void finish(QString text);
    bool write(QNetworkReply *reply);
    bool handOff(const QString &archive);
    QNetworkAccessManager network;
    QUrl package;
    QString version;
    QString message;
    QCryptographicHash hash{QCryptographicHash::Sha256};
    QByteArray digest;
    qint64 expectedSize = 0;
    qint64 receivedSize = 0;
    double fraction = 0;
    bool active = false;
    bool writeFailed = false;
    std::unique_ptr<QSaveFile> file;
};
