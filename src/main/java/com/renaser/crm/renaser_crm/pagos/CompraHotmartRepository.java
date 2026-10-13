package com.renaser.crm.renaser_crm.pagos;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CompraHotmartRepository extends JpaRepository<CompraHotmart, UUID> {

    Optional<CompraHotmart> findByTransaccion(String transaccion);

    List<CompraHotmart> findByAsistenteId(UUID asistenteId);
}
