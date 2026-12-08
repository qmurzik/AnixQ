#include "updater.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QNetworkReply>
#include <QProcess>
#include <QRegularExpression>
#include <QStandardPaths>
#include <QTemporaryDir>
#include <QVersionNumber>
#include <utility>

namespace {
const QString releaseBase = QStringLiteral("https://github.com/qmurzik/AnixQ/releases/download/");
const QString archiveName = QStringLiteral("AnixQ-Qt-Windows-x64.zip");
const QRegularExpression tagPattern(QStringLiteral(R"(^windows-qt-v([0-9]+\.[0-9]+\.[0-9]+)$)"));
const QRegularExpression digestPattern(QStringLiteral(R"(^sha256:([a-f0-9]{64})$)"));
constexpr auto maxArchive = 250LL * 1024 * 1024;

QNetworkRequest request(const QUrl &url) {
    QNetworkRequest value(url);
    value.setRawHeader("User-Agent", "AnixQ-Windows");
    value.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
    value.setTransferTimeout(20000);
    return value;
}
}

Updater::Updater(QObject *parent) : QObject(parent) {}
bool Updater::supported() const {
#ifdef Q_OS_WIN
    return true;
#else
    return false;
#endif
}
void Updater::finish(QString text) {
    message = std::move(text);
    active = false;
    emit changed();
}

void Updater::check() {
    if (!supported() || active) return;
    active = true;
    fraction = 0;
    version.clear();
    message = QStringLiteral("Проверяем обновления…");
    emit changed();
    auto query = request(QUrl("https://api.github.com/repos/qmurzik/AnixQ/releases?per_page=30"));
    query.setRawHeader("Accept", "application/vnd.github+json");
    auto *reply = network.get(query);
    connect(reply, &QNetworkReply::finished, this, [this, reply] {
        reply->deleteLater();
        const auto response = QJsonDocument::fromJson(reply->readAll());
        if (reply->error() || !response.isArray()) {
            finish(QStringLiteral("Не удалось проверить обновления. Попробуйте позже."));
            return;
        }
        auto best = QVersionNumber::fromString(QCoreApplication::applicationVersion());
        for (const auto &row : response.array()) {
            const auto release = row.toObject();
            const auto tag = release.value("tag_name").toString();
            const auto match = tagPattern.match(tag);
            if (!match.hasMatch() || release.value("draft").toBool() || release.value("prerelease").toBool()) continue;
            const auto candidate = QVersionNumber::fromString(match.captured(1));
            if (candidate <= best) continue;
            const auto address = releaseBase + tag + "/" + archiveName;
            for (const auto &row : release.value("assets").toArray()) {
                const auto asset = row.toObject();
                const auto signature = digestPattern.match(asset.value("digest").toString());
                const auto size = asset.value("size").toInteger();
                if (asset.value("name").toString() != archiveName || asset.value("browser_download_url").toString() != address
                    || !signature.hasMatch() || size <= 0 || size > maxArchive) continue;
                best = candidate;
                version = match.captured(1);
                package = QUrl(address);
                digest = QByteArray::fromHex(signature.captured(1).toLatin1());
                expectedSize = size;
                break;
            }
        }
        finish(version.isEmpty() ? QStringLiteral("Установлена актуальная версия AnixQ.")
            : QStringLiteral("Доступна версия %1.").arg(version));
    });
}

void Updater::install() {
    if (!supported() || active || version.isEmpty()) return;
    QTemporaryDir directory(QDir::temp().filePath("anixq-update-XXXXXX"));
    if (!directory.isValid()) {
        finish(QStringLiteral("Не удалось создать папку для обновления."));
        return;
    }
    const auto location = directory.path();
    directory.setAutoRemove(false);
    const auto archive = directory.filePath(archiveName);
    file = std::make_unique<QSaveFile>(archive);
    if (!file->open(QIODevice::WriteOnly)) {
        file.reset();
        QDir(location).removeRecursively();
        finish(QStringLiteral("Не удалось записать обновление."));
        return;
    }
    active = true;
    hash.reset();
    receivedSize = 0;
    fraction = 0;
    writeFailed = false;
    message = QStringLiteral("Скачиваем AnixQ %1…").arg(version);
    emit changed();
    auto *reply = network.get(request(package));
    connect(reply, &QIODevice::readyRead, this, [this, reply] {
        if (!write(reply)) {
            writeFailed = true;
            reply->abort();
        }
    });
    connect(reply, &QNetworkReply::finished, this, [this, reply, archive, location] {
        reply->deleteLater();
        const bool valid = !reply->error() && !writeFailed && write(reply) &&
            receivedSize == expectedSize && hash.result() == digest && file->commit();
        file.reset();
        if (!valid || !handOff(archive)) {
            QDir(location).removeRecursively();
            finish(valid ? QStringLiteral("Не удалось запустить установщик.")
                : QStringLiteral("Архив не прошёл проверку или загрузка прервалась."));
        }
    });
}

bool Updater::write(QNetworkReply *reply) {
    const auto data = reply->readAll();
    if (data.size() > expectedSize - receivedSize || file->write(data) != data.size()) return false;
    receivedSize += data.size();
    hash.addData(data);
    fraction = double(receivedSize) / double(expectedSize);
    emit changed();
    return true;
}

bool Updater::handOff(const QString &archive) {
#ifdef Q_OS_WIN
    QFile script(":/anixq/install-update.ps1");
    if (!script.open(QIODevice::ReadOnly)) return false;
    QProcess process;
    auto environment = QProcessEnvironment::systemEnvironment();
    environment.insert("ANIXQ_UPDATE_ARCHIVE", QDir::toNativeSeparators(archive));
    environment.insert("ANIXQ_UPDATE_VERSION", version);
    environment.insert("ANIXQ_UPDATE_PID", QString::number(QCoreApplication::applicationPid()));
    environment.insert("ANIXQ_UPDATE_SHA256", QString::fromLatin1(digest.toHex()));
    const auto systemRoot = environment.value("SystemRoot");
    if (systemRoot.isEmpty()) return false;
    process.setProcessEnvironment(environment);
    process.setProgram(QDir(systemRoot).filePath("System32/WindowsPowerShell/v1.0/powershell.exe"));
    const auto code = QString::fromUtf8(script.readAll());
    const QByteArray utf16(reinterpret_cast<const char *>(code.utf16()), code.size() * sizeof(char16_t));
    process.setArguments({"-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand",
                          QString::fromLatin1(utf16.toBase64())});
    if (!process.startDetached()) return false;
    finish(QStringLiteral("Архив проверен. Открываем новую версию…"));
    QCoreApplication::quit();
    return true;
#else
    Q_UNUSED(archive);
    return false;
#endif
}
