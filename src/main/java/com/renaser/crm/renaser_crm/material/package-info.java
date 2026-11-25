/**
 * Biblioteca de material por marca (spec 040, C6): piezas (imagen, video, audio, PDF o enlace) con palabras clave que el bot envía cuando una
 * persona las pide. El archivo vive en el almacén ({@code AlmacenDeArchivos}); la pieza, su marca y sus topes, en {@code material} y
 * {@code biblioteca_ajuste}. El bot recibe la lista en la publicación {@code marca:<id>} (sin claves ni enlaces) y pide el enlace firmado
 * justo antes de enviar ({@code EnlacesDeMaterial}).
 *
 * <p>Solo agrega: una marca sin piezas se comporta y publica exactamente igual que antes. Necesita de {@code marcas} únicamente el puerto
 * {@code ConsultaDeMarcas}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Biblioteca de material")
package com.renaser.crm.renaser_crm.material;
