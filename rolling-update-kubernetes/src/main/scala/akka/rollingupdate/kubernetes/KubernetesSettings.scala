/*
 * Copyright (C) 2017-2025 Lightbend Inc. <https://akka.io>
 */

package akka.rollingupdate.kubernetes

import akka.annotation.InternalApi
import com.typesafe.config.Config

import java.util.Locale
import scala.concurrent.duration._
import scala.jdk.DurationConverters._

/**
 * INTERNAL API
 */
@InternalApi
private[kubernetes] object KubernetesSettings {

  private implicit class HasDefined(val config: Config) {
    def hasDefined(key: String): Boolean =
      config.hasPath(key) &&
      config.getString(key).trim.nonEmpty &&
      config.getString(key) != s"<$key>"

    def optDefinedValue(key: String): Option[String] =
      if (hasDefined(key)) Some(config.getString(key)) else None
  }

  def apply(config: Config): KubernetesSettings = {
    val crName = config.getString("custom-resource.cr-name") match {
      case ""   => None
      case name => Some(name)
    }

    val customResourceSettings = new CustomResourceSettings(
      enabled = config.getBoolean("custom-resource.enabled"),
      crName = crName,
      cleanupAfter = config.getDuration("custom-resource.cleanup-after").toScala,
      apiVersion = config.getString("custom-resource.api-version"),
      kind = config.getString("custom-resource.kind"),
      configuredPlural = config.getString("custom-resource.plural")
    )

    new KubernetesSettings(
      config.getString("api-ca-path"),
      config.getString("api-token-path"),
      config.getString("api-service-host"),
      config.getInt("api-service-port"),
      config.getDuration("api-token-reload-interval").toScala,
      config.optDefinedValue("namespace"),
      config.getString("namespace-path"),
      config.getString("pod-name"),
      config.getBoolean("secure-api-server"),
      config.getDuration("api-service-request-timeout").toScala,
      customResourceSettings,
      config.getString("revision-annotation")
    )
  }
}

/**
 * INTERNAL API
 */
@InternalApi
private[kubernetes] class KubernetesSettings(
    val apiCaPath: String,
    val apiTokenPath: String,
    val apiServiceHost: String,
    val apiServicePort: Int,
    val apiTokenTtl: FiniteDuration,
    val namespace: Option[String],
    val namespacePath: String,
    val podName: String,
    val secure: Boolean,
    val apiServiceRequestTimeout: FiniteDuration,
    val customResourceSettings: CustomResourceSettings,
    val revisionAnnotation: String,
    val bodyReadTimeout: FiniteDuration = 1.second,
    // Note: for token testability
    val insecureTokens: Boolean = false
)

/**
 * INTERNAL API
 */
@InternalApi
private[kubernetes] class CustomResourceSettings(
    val enabled: Boolean,
    val crName: Option[String],
    val cleanupAfter: FiniteDuration,
    val apiVersion: String,
    val kind: String,
    configuredPlural: String
) {
  val group: String = apiVersion.takeWhile(_ != '/')

  val version: String = apiVersion.drop(group.length + 1)

  val plural: String =
    if (configuredPlural.trim.isEmpty) kind.toLowerCase(Locale.ROOT) + "s"
    else configuredPlural

  // only validated when used, so that an invalid value doesn't affect other users of KubernetesSettings
  if (enabled) validate()

  private def validate(): Unit = {
    val label = "[a-z0-9]([-a-z0-9]*[a-z0-9])?"

    def check(setting: String, value: String, valid: Boolean, expected: String): Unit =
      if (!valid)
        throw new IllegalArgumentException(
          s"akka.rollingupdate.kubernetes.custom-resource.$setting must be $expected, was [$value]")

    // DNS-1035 label, which unlike the labels of the group must start with a letter
    def isDns1035Label(value: String): Boolean =
      value.length <= 63 && value.matches("[a-z]([-a-z0-9]*[a-z0-9])?")

    check(
      "api-version",
      apiVersion,
      apiVersion.contains('/') && group.length <= 253 && group.matches(s"$label(\\.$label)+") && isDns1035Label(
        version),
      "<group>/<version>, with a lowercase DNS subdomain containing a dot as group and a DNS-1035 label as version"
    )
    check(
      "kind",
      kind,
      kind.length <= 63 && kind.matches("[A-Za-z]([-A-Za-z0-9]*[A-Za-z0-9])?"),
      "at most 63 letters, digits or '-', starting with a letter and not ending with '-'"
    )
    check("plural", plural, isDns1035Label(plural), "a DNS-1035 label")
  }
}
