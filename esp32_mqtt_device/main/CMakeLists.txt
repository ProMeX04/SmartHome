cmake_minimum_required(VERSION 3.5)

set(COMPONENT_SRCS "main.c")
set(COMPONENT_PRIV_REQUIRES esp_wifi mqtt nvs_flash json driver)
register_component()