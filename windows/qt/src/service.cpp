#include "service.hpp"

#include <QClipboard>
#include <QGuiApplication>

#include <QCoreApplication>
#include <QDir>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QNetworkReply>
#include <QNetworkInterface>
#include <QNetworkRequest>
#include <QStandardPaths>

bool Service::localFileExists(const QUrl &file) const {
    return file.isLocalFile() && QFileInfo(file.toLocalFile()).isFile();
}

QStringList Service::localAddresses() const {
    QStringList addresses;
    for (const auto &iface : QNetworkInterface::allInterfaces()) {
        const auto flags = iface.flags();
        if (!flags.testFlag(QNetworkInterface::IsUp) || flags.testFlag(QNetworkInterface::IsLoopBack)) continue;
        for (const auto &entry : iface.addressEntries()) {
            const auto ip = entry.ip();
            if (ip.protocol() != QAbstractSocket::IPv4Protocol || (!ip.isPrivateUse() && !ip.isLinkLocal())) continue;
            addresses.append(ip.toString());
        }
    }
    addresses.removeDuplicates();
    return addresses;
}

Service::Service(QObject *parent) : QObject(parent) {
    const auto path = QCoreApplication::applicationDirPath();
#ifdef Q_OS_WIN
    process.setProgram(path + "/anixq-service.exe");
#else
    process.setProgram(path + "/anixq-service");
#endif
    process.setArguments({QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation)});
    connect(&process, &QProcess::readyReadStandardOutput, this, [this] {
        incoming += process.readAllStandardOutput();
        qsizetype end;
        while ((end = incoming.indexOf('\n')) >= 0) {
            const auto body = QJsonDocument::fromJson(incoming.left(end)).object();
            incoming.remove(0, end + 1);
            if (body.contains("event")) emit event(body.toVariantMap());
            else if (body.contains("id")) emit response(body["id"].toInt(),
                body["data"].toVariant(), body["error"].toString());
        }
    });
    connect(&process, &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
        if (error == QProcess::FailedToStart) emit problem("Не удалось запустить службу AnixQ.");
    });
    connect(&process, &QProcess::finished, this, [this](int code, QProcess::ExitStatus) {
        if (code != 0) emit problem("Служба каталогов завершилась. Перезапустите AnixQ.");
    });
    process.setProcessChannelMode(QProcess::SeparateChannels);
    connect(&process, &QProcess::readyReadStandardError, this, [this] {
        const auto messages = process.readAllStandardError().trimmed();
        if (!messages.isEmpty()) qWarning("AnixQ service: %s", messages.constData());
    });
    process.start();
}

Service::~Service() {
    if (process.state() == QProcess::NotRunning) return;
    flush();
    process.closeWriteChannel();
    if (!process.waitForFinished(800)) {
        process.kill();
        process.waitForFinished(1500);
    }
}

void Service::flush() {
    while (process.bytesToWrite() > 0 && process.waitForBytesWritten(100)) { }
}

int Service::request(const QString &method, const QVariantMap &arguments) {
    const int id = ++serial;
    const auto payload = QJsonDocument(QJsonObject{
        {"id", id}, {"method", method}, {"args", QJsonObject::fromVariantMap(arguments)}
    }).toJson(QJsonDocument::Compact) + '\n';
    if (process.write(payload) != payload.size()) {
        QMetaObject::invokeMethod(this, [this, id] {
            emit response(id, {}, "Служба каталогов недоступна.");
        }, Qt::QueuedConnection);
    }
    return id;
}

class CoverManager final : public QNetworkAccessManager {
public:
    using QNetworkAccessManager::QNetworkAccessManager;
protected:
    QNetworkReply *createRequest(Operation operation, const QNetworkRequest &original, QIODevice *body) override {
        auto request = original;
        const auto host = request.url().host().toLower();
        if (host == "cover.cdnlibs.org" || host == "cover.imglib.info" || host == "cover.mangalib.me") {
            request.setRawHeader("Referer", "https://anilib.me/");
        }
        request.setTransferTimeout(8000);
        return QNetworkAccessManager::createRequest(operation, request, body);
    }
};

QNetworkAccessManager *CoverNetwork::create(QObject *parent) {
    return new CoverManager(parent);
}

void Service::copyText(const QString &text) {
    QGuiApplication::clipboard()->setText(text);
}
