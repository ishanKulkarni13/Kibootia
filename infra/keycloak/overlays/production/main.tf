# Production overlay: the shared base and nothing else. No demo user, TLS required, and the mail server of the
# deployment. Every value comes from the deployment's settings and secret files.

variable "keycloak_url" {
  type = string
}

variable "keycloak_admin_password" {
  type      = string
  sensitive = true
}

variable "public_base_url" {
  type = string

  validation {
    condition     = startswith(var.public_base_url, "https://")
    error_message = "The public address of a production installation starts with https://."
  }
}

variable "web_client_secret" {
  type      = string
  sensitive = true
}

variable "admin_client_secret" {
  type      = string
  sensitive = true
}

variable "smtp_host" {
  type = string
}

variable "smtp_port" {
  type    = number
  default = 587
}

variable "smtp_from" {
  type = string
}

variable "smtp_username" {
  description = "Empty for a mail server that asks for no sign-in."
  type        = string
  default     = ""
}

variable "smtp_password" {
  type      = string
  sensitive = true
  default   = ""
}

variable "smtp_starttls" {
  type    = bool
  default = true
}

variable "smtp_ssl" {
  type    = bool
  default = false
}

terraform {
  required_providers {
    keycloak = {
      source  = "keycloak/keycloak"
      version = "5.10.0"
    }
  }
}

provider "keycloak" {
  client_id = "admin-cli"
  username  = "admin"
  password  = var.keycloak_admin_password
  url       = var.keycloak_url
  realm     = "master"
}

module "base" {
  source = "../../base"

  public_base_url     = var.public_base_url
  web_client_secret   = var.web_client_secret
  admin_client_secret = var.admin_client_secret
  ssl_required        = "external"
  smtp = {
    host     = var.smtp_host
    port     = var.smtp_port
    from     = var.smtp_from
    username = var.smtp_username
    password = var.smtp_password
    starttls = var.smtp_starttls
    ssl      = var.smtp_ssl
  }
}
