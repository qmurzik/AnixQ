#pragma once

#include <QNetworkAccessManager>
#include <QQmlNetworkAccessManagerFactory>
#include <QProcess>
#include <QStringList>
#include <QUrl>
#include <QVariantMap>

class Service final : public QObject {
    Q_OBJECT
public:
    explicit Service(QObject *parent = nullptr);
    ~Service() override;
    Q_INVOKABLE int request(const QString &method, const QVariantMap &arguments = {});
    Q_INVOKABLE void flush();
    Q_INVOKABLE void copyText(const QString &text);
    Q_INVOKABLE QStringList localAddresses() const;
    Q_INVOKABLE bool localFileExists(const QUrl &file) const;
signals:
    void response(int id, QVariant data, QString error);
    void event(QVariantMap data);
    void problem(QString message);
private:
    QProcess process;
    QByteArray incoming;
    int serial = 0;
};

class CoverNetwork final : public QQmlNetworkAccessManagerFactory {
    QNetworkAccessManager *create(QObject *parent) override;
};
